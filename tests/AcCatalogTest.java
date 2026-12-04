package com.remoteluno.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class AcCatalogTest {
    private static void require(boolean good,String message){if(!good)throw new AssertionError(message);}
    public static void main(String[] args) throws Exception {
        Path index=Paths.get(args[0]),pack=Paths.get(args[1]);
        List<AcCatalog.Profile> profiles=AcCatalog.readIndex(Files.newBufferedReader(index,StandardCharsets.UTF_8));
        Set<String> brands=new HashSet<>();
        long size=0;int tested=0;
        for(AcCatalog.Profile p:profiles){
            size+=p.length;brands.add(p.brand.toLowerCase(Locale.ROOT));
            AcCatalog.Remote remote=AcCatalog.readRemote(Files.newInputStream(pack),p);
            require(IrSignal.decode(remote.off).frequency==38000,p.id+" off");
            if(!remote.on.isEmpty())require(IrSignal.decode(remote.on).frequency==38000,p.id+" start frame");
            if(p.id.equals("rovex-aux"))require(!remote.on.isEmpty(),"AUX needs its captured start frame");
            AcCatalog.Setting initial=remote.initial();
            for(int field=0;field<4;field++)for(String choice:remote.options(initial,field))
                require(remote.choose(initial,field,choice).value(field).equals(choice),p.id+" selection");
            for(AcCatalog.Setting setting:remote.settings){
                IrSignal signal=IrSignal.decode(setting.signal);
                require((signal.timings.length&1)==1,p.id+" frame starts and ends with a mark");tested++;
            }
            if(p.id.equals("rovex-electra")){
                require(p.matches("ровекс 102e")&&p.trial,"Rovex model searchable and marked trial");
                IrSignal signal=IrSignal.decode(initial.signal);
                int[] raw=decodeElectra(signal);
                require(Arrays.equals(raw,new int[]{0xc3,0x87,0xe0,0,0xa0,0,0x20,0,0,0x20,0,8,0x12}),
                    "Rovex 24 C / Cool / Auto frame "+Arrays.toString(raw));
                int[] off=decodeElectra(IrSignal.decode(remote.off));
                require(off[9]==0&&off[12]==0xf2,"Rovex uses a discrete power-off command");
            }
        }
        require(size==Files.size(pack),"AC asset size");
        require(tested>=20000&&brands.size()>=90&&brands.contains("rovex"),"AC catalog coverage");
        try{AcCatalog.readIndex(new StringReader("test\tA\tB\tcatalog\t4\t2\n"));
            throw new AssertionError("Invalid byte ranges accepted");
        }catch(IOException expected){}
        System.out.println("AC: "+profiles.size()+" profiles / "+brands.size()+" brands / "+tested+" frames");
    }
    private static int[] decodeElectra(IrSignal s){
        require(s.timings.length==211&&s.timings[0]==9166&&s.timings[1]==4470,"Electra framing");
        int[] bytes=new int[13];
        for(int i=0;i<104;i++)if(s.timings[3+2*i]>1000)bytes[i/8]|=1<<(i%8);
        return bytes;
    }
}
