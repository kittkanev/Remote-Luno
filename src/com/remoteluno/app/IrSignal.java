package com.remoteluno.app;

final class IrSignal {
    final int frequency;
    final int[] timings;
    private IrSignal(int frequency, int[] timings) {
        this.frequency=frequency;
        this.timings=timings;
        int total=0;
        if (frequency<20000 || frequency>65000 || timings.length<3 || timings.length>1024)
            throw new IllegalArgumentException("Invalid IR signal");
        for (int t:timings) {
            if (t<=0 || t>160000) throw new IllegalArgumentException("Invalid pulse");
            total+=t;
        }
        if (total>750000) throw new IllegalArgumentException("Invalid frame duration");
    }
    static IrSignal decode(String value) {
        String[] parts=value.split(":",-1);
        if (parts.length!=3) throw new IllegalArgumentException("Invalid signal data");
        if (parts[0].equals("raw")) {
            String[] pulses=parts[2].split(",");
            if (pulses.length>1024) throw new IllegalArgumentException("Too many pulses");
            int[] timings=new int[pulses.length];
            for(int i=0;i<timings.length;i++) timings[i]=Integer.parseInt(pulses[i]);
            return new IrSignal(Integer.parseInt(parts[1]),timings);
        }
        int a=octet(parts[1],0), b=parts[1].length()==4 ? octet(parts[1],2) : 255-a;
        int c=octet(parts[2],0), d=parts[2].length()==4 ? octet(parts[2],2) : 255-c;
        switch(parts[0]) {
            case "NEC":
            case "NECext":
            case "Samsung32":
                int[] timings=new int[67];
                boolean samsung=parts[0].equals("Samsung32");
                timings[0]=samsung?4500:9000;
                timings[1]=4500;
                int[] data={a,b,c,d};
                for(int bit=0;bit<32;bit++){
                    timings[2+2*bit]=560;
                    timings[3+2*bit]=(data[bit/8]&(1<<(bit%8)))!=0?1690:560;
                }
                timings[66]=560;
                return new IrSignal(38000,timings);
            case "SIRC":
            case "SIRC15":
            case "SIRC20":
                int bits=parts[0].equals("SIRC")?12:parts[0].equals("SIRC15")?15:20;
                int word=c|(a<<7)|(bits==20?(b<<15):0);
                return sony(word,bits);
            default: throw new IllegalArgumentException("Unsupported IR protocol");
        }
    }
    private static int octet(String s,int offset) {
        return Integer.parseInt(s.substring(offset,offset+2),16);
    }
    private static IrSignal sony(int word,int bits) {
        // Sony remotes repeat a key frame at 45 ms intervals.
        int[] data=new int[(bits*2+2)*3-1];
        int i=0;
        for(int frame=0;frame<3;frame++){
            int elapsed=3000;
            data[i++]=2400;
            data[i++]=600;
            for(int bit=0;bit<bits;bit++){
                int mark=(word&(1<<bit))==0?600:1200;
                data[i++]=mark;
                elapsed+=mark;
                if(bit+1<bits){data[i++]=600;elapsed+=600;}
            }
            if(frame<2) data[i++]=45000-elapsed;
        }
        return new IrSignal(40000,data);
    }
}
