package com.remoteluno.app;
import java.io.*;
import java.util.Arrays;
import java.nio.charset.StandardCharsets;

public final class PjLinkTest {
    private static void require(boolean value,String what){if(!value)throw new AssertionError(what);}
    private static ByteArrayInputStream stream(String wire){return new ByteArrayInputStream(wire.getBytes(StandardCharsets.US_ASCII));}
    public static void main(String[] args) throws Exception {
        require(Arrays.equals(PjLink.privateIp("192.168.1.50"),new byte[]{(byte)192,(byte)168,1,50}),"private IPv4 bytes");
        for(String invalid:new String[]{"8.8.8.8","127.0.0.1","192.168.1.255","192.168.1.50:4352","localhost","172.32.0.8","0.0.0.0","192.168.001.4"}){
            try {PjLink.privateIp(invalid);throw new AssertionError(invalid);} catch(IllegalArgumentException expected){}
        }
        ByteArrayOutputStream request=new ByteArrayOutputStream();
        require(PjLink.exchange(stream("PJLINK 0\r%1POWR=3\r"),request,"",PjLink.Action.STATUS).contains("прогревается"),"status response");
        require(request.toString("US-ASCII").equals("%1POWR ?\r"),"status frame");
        request.reset();
        PjLink.exchange(stream("PJLINK 1 12345678\r%2SVOL=OK\r"),request,"pw",PjLink.Action.VOLUME_UP);
        require(request.toString("US-ASCII").equals("7479508efd1999879bc0ed75c68cb904%2SVOL 1\r"),"auth and class-2 volume");
        for(String rejected:new String[]{"PJLINK 2 abc\r","HTTP/1.1 200 OK\r","PJLINK 0\r%1AVMT=OK\r","PJLINK 0\r%1POWR=ERR3\r"}) {
            try {PjLink.exchange(stream(rejected),new ByteArrayOutputStream(),"pw",PjLink.Action.ON);throw new AssertionError(rejected);}
            catch(IOException expected){}
        }
        System.out.println("OK: PJLink framing, statuses, authentication, and local IPv4 validation");
    }
}
