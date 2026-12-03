package com.remoteluno.app;
import java.io.*;
import java.util.*;

final class LabTest {
    static void same(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError(a+" != "+b);}
    static IrLab.Trace trace(String wire){
        IrSignal s=IrSignal.decode(wire);return new IrLab.Trace(wire,s.frequency,s.timings);
    }
    public static void main(String[] args)throws Exception{
        IrLab.Trace a=trace("NECext:874e:17e8");
        same("NEC/87 4E 17 E8",a.id());
        same(a.id(),IrLab.read(new StringReader(a.csv())).get(0).id());
        same(100,IrLab.similarity(a,IrLab.read(new StringReader(a.csv())).get(0)));
        same("Samsung32/07 07 02 FD",trace("Samsung32:0707:02").id());
        same("Sony SIRC-12/A=1 C=15",trace("SIRC:01:15").id());
        same("Sony SIRC-20/A=1F01 C=15",trace("SIRC20:011f:15").id());
        String header="Filetype: IR signals file\nVersion: 1\n#\n";
        String test=header+"name: inFocus\ntype: parsed\nprotocol: NECext\naddress: 87 4E 00 00\ncommand: 17 E8 00 00\n#\n";
        same(a.id(),IrLab.read(new StringReader(test)).get(0).id());
        same("RAW",IrLab.read(new StringReader(header+"name: test\ntype: raw\nfrequency: 38000\nduty_cycle: .33\ndata: 501 999 503\n")).get(0).protocol);
        for(String bad:new String[]{"plain",a.csv().replace("mark","space"), header+"name: test\ntype: raw\nfrequency: 38000\ndata: 0 999 503\n",
            header+"name: test\ntype: raw\nfrequency: 38000\ndata: 250 "+String.join("", Collections.nCopies(2050,"800 "))+"\n"}){
            try{IrLab.read(new StringReader(bad));throw new AssertionError("Invalid trace accepted");}catch(IOException expected){}
        }
        try(Reader in=new InputStreamReader(new FileInputStream(args[0]),java.nio.charset.StandardCharsets.UTF_8)){
            Map<String,List<String>> match=IrLab.matches(Catalog.load(in));
            if(match.size()<200||!match.get(a.id()).stream().anyMatch(x->x.contains("IN5148HD")))throw new AssertionError("Catalog match");
            System.out.println("OK: decoded vectors, CSV round-trip, input limits, and "+match.size()+" distinct catalog codes");
        }
    }
}
