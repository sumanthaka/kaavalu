package main

import (
	"net"
	"testing"
)

type fakeConn struct {
	net.Conn
	addr   string
	closed bool
}

func (c *fakeConn) RemoteAddr() net.Addr { a, _ := net.ResolveTCPAddr("tcp", c.addr); return a }
func (c *fakeConn) Close() error         { c.closed = true; return nil }

func TestPlaybackSlotsAreFairBetweenDevices(t *testing.T) {
	p := &RTSPProxy{MaxPlaybacks: 2}
	phone1 := &fakeConn{addr: "100.64.0.2:40001"}
	phone2 := &fakeConn{addr: "100.64.0.2:40002"}
	tablet := &fakeConn{addr: "100.64.0.3:40001"}
	if !p.claimPlayback(phone1) || !p.claimPlayback(phone2) {
		t.Fatal("phone should get both slots")
	}
	if p.claimPlayback(tablet) {
		t.Fatal("tablet must be refused, not close the phone's videos")
	}
	if phone1.closed || phone2.closed {
		t.Fatal("phone's playbacks were closed by another device")
	}
	// Jumping in time on the phone replaces its own oldest playback.
	phone3 := &fakeConn{addr: "100.64.0.2:40003"}
	if !p.claimPlayback(phone3) || !phone1.closed || phone2.closed {
		t.Fatal("phone's new playback should replace its own oldest")
	}
	p.releasePlayback(phone2)
	if !p.claimPlayback(tablet) {
		t.Fatal("tablet should get the freed slot")
	}
}
