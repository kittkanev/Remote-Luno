package com.remoteluno.app;
import java.nio.file.*;
import java.util.*;

public final class CatalogTest {
    private static void require(boolean value,String what){
        if(!value) throw new AssertionError(what);
    }
    static int byteAt(int[] timing,int index){
        int out=0;
        for(int i=0;i<8;i++) if(timing[3+2*(index*8+i)]>1000) out|=1<<i;
        return out;
    }
    public static void main(String[] args) throws Exception {
        List<Catalog.Profile> profiles=Catalog.load(Files.newBufferedReader(Paths.get(args[0])));
        Map<String,Integer> counts=new TreeMap<>();
        boolean hasXiaomiTv=false; int withVolume=0;
        for(Catalog.Profile p:profiles){
            IrSignal s=IrSignal.decode(p.command);
            require(s.frequency>0 && s.timings.length>=3,p.key);
            counts.merge(p.category,1,Integer::sum);
            for(String cmd:new String[]{p.down,p.mute,p.up})if(!cmd.isEmpty())IrSignal.decode(cmd);
            if(!p.down.isEmpty()&&!p.up.isEmpty())withVolume++;
            if(p.key.equals("manual-0") || p.key.equals("manual-1")){
                require(byteAt(IrSignal.decode(p.up).timings,2)==8,"InFocus volume +");
                require(byteAt(IrSignal.decode(p.down).timings,2)==4,"InFocus volume -");
            }
            if(p.brand.equals("Xiaomi")&&p.category.equals("TVs")) hasXiaomiTv=true;
        }
        require(counts.get("Projector")>=300,"projector coverage");
        require(hasXiaomiTv,"Xiaomi TV profile");
        require(withVolume>2000,"volume coverage");
        System.out.println("OK: profiles with both volume keys: "+withVolume);
        IrSignal focus=IrSignal.decode("NECext:874e:17e8");
        require(focus.frequency==38000 && focus.timings.length==67 && focus.timings[0]==9000
            && byteAt(focus.timings,0)==0x87 && byteAt(focus.timings,1)==0x4e
            && byteAt(focus.timings,2)==0x17 && byteAt(focus.timings,3)==0xe8,"InFocus golden vector");
        require(byteAt(IrSignal.decode("NECext:874e:3ac5").timings,2)==0x3a,"InFocus on");
        require(byteAt(IrSignal.decode("NECext:874e:39c6").timings,2)==0x39,"InFocus off");
        require(byteAt(IrSignal.decode("NEC:10:ef").timings,1)==0xef,"NEC address compliment");
        require(IrSignal.decode("Samsung32:0707:02").timings[0]==4500,"Samsung header");
        IrSignal sony=IrSignal.decode("SIRC:01:15");
        require(sony.frequency==40000 && sony.timings.length==77,"Sony repeat count");
        require(Arrays.stream(sony.timings,0,26).sum()==45000,"Sony frame period");
        try { IrSignal.decode("raw:38000:100,0,100"); throw new AssertionError("accepted zero"); }
        catch(IllegalArgumentException expected) {}
        System.out.println("OK: "+profiles.size()+" IR power profiles "+counts);
    }
}
