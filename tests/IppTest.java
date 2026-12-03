package com.remoteluno.app;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class IppTest {
    private static void check(boolean b){if(!b)throw new AssertionError();}
    private static void value(DataOutputStream t,int tag,String key,byte[] val)throws IOException{
        t.writeByte(tag);t.writeShort(key.length());t.writeBytes(key);t.writeShort(val.length);t.write(val);
    }
    private static void value(DataOutputStream t,int tag,String key,String val)throws IOException{
        value(t,tag,key,val.getBytes(StandardCharsets.US_ASCII));
    }
    private interface Checked {void run()throws IOException;}
    private static void reject(Checked r)throws Exception{
        try{r.run();throw new AssertionError("Expected IOException");}catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        Ipp.Endpoint ep=new Ipp.Endpoint(InetAddress.getByName("192.168.10.8"),631,"ipp/print",false);
        check(ep.uri.equals("ipp://192.168.10.8:631/ipp/print"));
        check(ep.url.toString().equals("http://192.168.10.8:631/ipp/print"));
        check(new Ipp.Endpoint(InetAddress.getByName("fd12::2"),631,"ipp/print",true).uri.startsWith("ipps://["));
        reject(()->new Ipp.Endpoint(InetAddress.getByName("8.8.8.8"),631,"ipp/print",false));
        reject(()->new Ipp.Endpoint(InetAddress.getByName("127.0.0.1"),631,"ipp/print",false));
        reject(()->new Ipp.Endpoint(InetAddress.getByName("192.168.10.8"),631,"//evil.example",false));
        reject(()->new Ipp.Endpoint(InetAddress.getByName("192.168.10.8"),631,"/../admin",false));

        ByteArrayOutputStream body=new ByteArrayOutputStream();
        DataOutputStream d=new DataOutputStream(body);
        d.writeShort(0x0200);d.writeShort(0);d.writeInt(517);d.writeByte(4);
        value(d,0x23,"printer-state",new byte[]{0,0,0,5});
        value(d,0x44,"printer-state-reasons","media-jam-error");
        value(d,0x44,"","media-empty-warning");
        value(d,0x44,"job-creation-attributes-supported","copies");
        value(d,0x44,"","sides");
        value(d,0x33,"copies-supported",new byte[]{0,0,0,1,0,0,0,15});
        value(d,0x49,"document-format-supported","application/pdf");
        value(d,0x22,"printer-is-accepting-jobs",new byte[]{0});
        d.writeByte(3);
        byte[] response=body.toByteArray();
        Ipp.Reply parsed=Ipp.parse(response,517);
        check(parsed.status().equals("Остановлен")&&parsed.reasons().equals("Замятие бумаги, Нет бумаги"));
        check(parsed.copies()==15&&parsed.supported("sides")&&!parsed.supported("media"));
        check(!parsed.flag("printer-is-accepting-jobs",true)&&parsed.options("document-format-supported").contains("application/pdf"));
        for(int i=0;i<response.length;i++){
            byte[] truncated=Arrays.copyOf(response,i);reject(()->Ipp.parse(truncated,517));
        }
        reject(()->Ipp.parse(response,516));
        reject(()->Ipp.parse(new byte[Ipp.MAX_REPLY+1],517));

        byte[] query=Ipp.request(Ipp.GET,ep.uri,517,null,1,Collections.emptyMap());
        check(query[3]==11&&(query[query.length-1]&255)==3);
        String wire=new String(query,StandardCharsets.ISO_8859_1);
        check(wire.contains("printer-state-reasons")&&!wire.contains("job-name"));
        Map<String,String> opts=new LinkedHashMap<>();
        opts.put("sides","two-sided-long-edge");opts.put("page-ranges","2-5");
        byte[] print=Ipp.request(Ipp.PRINT,ep.uri,517,"application/pdf",3,opts);
        String printWire=new String(print,StandardCharsets.ISO_8859_1);
        check(print[3]==2&&printWire.contains("ipp-attribute-fidelity")&&printWire.contains("copies")&&
            printWire.contains("two-sided-long-edge")&&printWire.contains("page-ranges\u0000\u0008\u0000\u0000\u0000\u0002\u0000\u0000\u0000\u0005"));
        check(Ipp.validPages("2-5")&&!Ipp.validPages("0-3")&&!Ipp.validPages("5-2")&&!Ipp.validPages("1-9999999"));
        System.out.println("IPP status, capabilities, print attributes and invalid endpoint/response checks passed");
    }
}
