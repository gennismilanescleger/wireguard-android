/* SPDX-License-Identifier: Apache-2.0
 *
 * Copyright © 2017-2022 Jason A. Donenfeld <Jason@zx2c4.com>. All Rights Reserved.
 */

package main

// #cgo LDFLAGS: -llog
// #include <android/log.h>
// #include <stdlib.h>
// int turboFlowAllowed(int protocol, const unsigned char *src, int src_len, int src_port, const unsigned char *dst, int dst_len, int dst_port);
import "C"

import (
	"fmt"
	"math"
	"net"
	"os"
	"os/signal"
	"runtime"
	"runtime/debug"
	"strings"
	"sync"
	"unsafe"

	"golang.org/x/sys/unix"
	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/ipc"
	"golang.zx2c4.com/wireguard/tun"
)

type AndroidLogger struct {
	level C.int
	tag   *C.char
}

func cstring(s string) *C.char {
	b, err := unix.BytePtrFromString(s)
	if err != nil {
		b := [1]C.char{}
		return &b[0]
	}
	return (*C.char)(unsafe.Pointer(b))
}

func (l AndroidLogger) Printf(format string, args ...interface{}) {
	C.__android_log_write(l.level, l.tag, cstring(fmt.Sprintf(format, args...)))
}

type TunnelHandle struct {
	device *device.Device
	uapi   net.Listener
}

var tunnelHandles map[int32]TunnelHandle

func init() {
	tunnelHandles = make(map[int32]TunnelHandle)
	signals := make(chan os.Signal)
	signal.Notify(signals, unix.SIGUSR2)
	go func() {
		buf := make([]byte, os.Getpagesize())
		for {
			select {
			case <-signals:
				n := runtime.Stack(buf, true)
				if n == len(buf) {
					n--
				}
				buf[n] = 0
				C.__android_log_write(C.ANDROID_LOG_ERROR, cstring("WireGuard/GoBackend/Stacktrace"), (*C.char)(unsafe.Pointer(&buf[0])))
			}
		}
	}()
}

// WG Turbo filtering TUN: wraps the real TUN and drops every packet
// whose flow does not belong to a chosen game (checked in Java via
// ConnectivityManager.getConnectionOwnerUid). The wireguard-go engine
// itself is untouched; with Turbo off this wrapper is never used.
type filteringTun struct {
	tun.Device
	mu    sync.Mutex
	cache map[string]bool
}

func flowAllowed(protocol int, src []byte, srcPort int, dst []byte, dstPort int) bool {
	if len(src) == 0 || len(dst) == 0 {
		return false
	}
	return C.turboFlowAllowed(C.int(protocol),
		(*C.uchar)(unsafe.Pointer(&src[0])), C.int(len(src)), C.int(srcPort),
		(*C.uchar)(unsafe.Pointer(&dst[0])), C.int(len(dst)), C.int(dstPort)) != 0
}

func (f *filteringTun) packetAllowed(pkt []byte) bool {
	if len(pkt) < 1 {
		return false
	}
	var protocol, srcPort, dstPort int
	var src, dst []byte
	switch pkt[0] >> 4 {
	case 4:
		if len(pkt) < 20 {
			return false
		}
		ihl := int(pkt[0]&0x0f) * 4
		if ihl < 20 || len(pkt) < ihl+4 {
			return false
		}
		if pkt[6]&0x3f != 0 || pkt[7] != 0 {
			return false // fragmented: cannot attribute safely
		}
		protocol = int(pkt[9])
		src, dst = pkt[12:16], pkt[16:20]
		if protocol == 6 || protocol == 17 {
			srcPort = int(pkt[ihl])<<8 | int(pkt[ihl+1])
			dstPort = int(pkt[ihl+2])<<8 | int(pkt[ihl+3])
		} else {
			return false
		}
	case 6:
		if len(pkt) < 44 {
			return false
		}
		protocol = int(pkt[6])
		src, dst = pkt[8:24], pkt[24:40]
		if protocol == 6 || protocol == 17 {
			srcPort = int(pkt[40])<<8 | int(pkt[41])
			dstPort = int(pkt[42])<<8 | int(pkt[43])
		} else {
			return false // extension headers / other protocols: fail closed
		}
	default:
		return false
	}
	key := fmt.Sprintf("%d|%s:%d>%s:%d", protocol, net.IP(src), srcPort, net.IP(dst), dstPort)
	f.mu.Lock()
	if f.cache == nil {
		f.cache = make(map[string]bool)
	}
	if allowed, ok := f.cache[key]; ok {
		f.mu.Unlock()
		return allowed
	}
	f.mu.Unlock()
	allowed := flowAllowed(protocol, src, srcPort, dst, dstPort)
	f.mu.Lock()
	if len(f.cache) > 4096 {
		f.cache = make(map[string]bool)
	}
	f.cache[key] = allowed
	f.mu.Unlock()
	return allowed
}

func (f *filteringTun) Read(bufs [][]byte, sizes []int, offset int) (int, error) {
	for {
		n, err := f.Device.Read(bufs, sizes, offset)
		if err != nil || n == 0 {
			return n, err
		}
		kept := 0
		for i := 0; i < n; i++ {
			if f.packetAllowed(bufs[i][offset : offset+sizes[i]]) {
				if kept != i {
					copy(bufs[kept][offset:], bufs[i][offset:offset+sizes[i]])
					sizes[kept] = sizes[i]
				}
				kept++
			}
		}
		if kept > 0 {
			return kept, nil
		}
	}
}

//export wgTurnOn
func wgTurnOn(interfaceName string, tunFd int32, settings string) int32 {
	return wgTurnOnInternal(interfaceName, tunFd, settings, false)
}

//export wgTurnOnFiltered
func wgTurnOnFiltered(interfaceName string, tunFd int32, settings string) int32 {
	return wgTurnOnInternal(interfaceName, tunFd, settings, true)
}

func wgTurnOnInternal(interfaceName string, tunFd int32, settings string, filtered bool) int32 {
	tag := cstring("WireGuard/GoBackend/" + interfaceName)
	logger := &device.Logger{
		Verbosef: AndroidLogger{level: C.ANDROID_LOG_DEBUG, tag: tag}.Printf,
		Errorf:   AndroidLogger{level: C.ANDROID_LOG_ERROR, tag: tag}.Printf,
	}

	realTun, name, err := tun.CreateUnmonitoredTUNFromFD(int(tunFd))
	if err != nil {
		unix.Close(int(tunFd))
		logger.Errorf("CreateUnmonitoredTUNFromFD: %v", err)
		return -1
	}

	logger.Verbosef("Attaching to interface %v", name)
	var tunDevice tun.Device = realTun
	if filtered {
		tunDevice = &filteringTun{Device: realTun}
	}
	device := device.NewDevice(tunDevice, conn.NewStdNetBind(), logger)

	err = device.IpcSet(settings)
	if err != nil {
		unix.Close(int(tunFd))
		logger.Errorf("IpcSet: %v", err)
		return -1
	}
	device.DisableSomeRoamingForBrokenMobileSemantics()

	var uapi net.Listener

	uapiFile, err := ipc.UAPIOpen(name)
	if err != nil {
		logger.Errorf("UAPIOpen: %v", err)
	} else {
		uapi, err = ipc.UAPIListen(name, uapiFile)
		if err != nil {
			uapiFile.Close()
			logger.Errorf("UAPIListen: %v", err)
		} else {
			go func() {
				for {
					conn, err := uapi.Accept()
					if err != nil {
						return
					}
					go device.IpcHandle(conn)
				}
			}()
		}
	}

	err = device.Up()
	if err != nil {
		logger.Errorf("Unable to bring up device: %v", err)
		uapiFile.Close()
		device.Close()
		return -1
	}
	logger.Verbosef("Device started")

	var i int32
	for i = 0; i < math.MaxInt32; i++ {
		if _, exists := tunnelHandles[i]; !exists {
			break
		}
	}
	if i == math.MaxInt32 {
		logger.Errorf("Unable to find empty handle")
		uapiFile.Close()
		device.Close()
		return -1
	}
	tunnelHandles[i] = TunnelHandle{device: device, uapi: uapi}
	return i
}

//export wgTurnOff
func wgTurnOff(tunnelHandle int32) {
	handle, ok := tunnelHandles[tunnelHandle]
	if !ok {
		return
	}
	delete(tunnelHandles, tunnelHandle)
	if handle.uapi != nil {
		handle.uapi.Close()
	}
	handle.device.Close()
}

//export wgGetSocketV4
func wgGetSocketV4(tunnelHandle int32) int32 {
	handle, ok := tunnelHandles[tunnelHandle]
	if !ok {
		return -1
	}
	bind, _ := handle.device.Bind().(conn.PeekLookAtSocketFd)
	if bind == nil {
		return -1
	}
	fd, err := bind.PeekLookAtSocketFd4()
	if err != nil {
		return -1
	}
	return int32(fd)
}

//export wgGetSocketV6
func wgGetSocketV6(tunnelHandle int32) int32 {
	handle, ok := tunnelHandles[tunnelHandle]
	if !ok {
		return -1
	}
	bind, _ := handle.device.Bind().(conn.PeekLookAtSocketFd)
	if bind == nil {
		return -1
	}
	fd, err := bind.PeekLookAtSocketFd6()
	if err != nil {
		return -1
	}
	return int32(fd)
}

//export wgGetConfig
func wgGetConfig(tunnelHandle int32) *C.char {
	handle, ok := tunnelHandles[tunnelHandle]
	if !ok {
		return nil
	}
	settings, err := handle.device.IpcGet()
	if err != nil {
		return nil
	}
	return C.CString(settings)
}

//export wgVersion
func wgVersion() *C.char {
	info, ok := debug.ReadBuildInfo()
	if !ok {
		return C.CString("unknown")
	}
	for _, dep := range info.Deps {
		if dep.Path == "golang.zx2c4.com/wireguard" {
			parts := strings.Split(dep.Version, "-")
			if len(parts) == 3 && len(parts[2]) == 12 {
				return C.CString(parts[2][:7])
			}
			return C.CString(dep.Version)
		}
	}
	return C.CString("unknown")
}

func main() {}
