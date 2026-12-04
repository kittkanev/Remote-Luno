package com.remoteluno.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;

final class AcCatalog {
    private static final String[] MODES={"cool","heat","dry","fan","auto"};
    private static final String[] FANS={"auto","silence","quiet","low","mid","high","turbo"};
    private static final String[] SWINGS={"-","stop_swing","off","swing","on"};
    static final class Profile {
        final String id, brand, model;
        final boolean trial;
        final long offset;
        final int length;
        Profile(String[] row) {
            id=row[0]; brand=row[1]; model=row[2]; trial=row[3].equals("test");
            offset=Long.parseLong(row[4]);length=Integer.parseInt(row[5]);
        }
        String title(){return brand+" · "+model;}
        boolean matches(String query){
            String key=(title()+" "+(brand.equals("Rovex")?"ровекс":brand)).toLowerCase(Locale.ROOT);
            for(String token:query.toLowerCase(Locale.ROOT).trim().split("\\s+"))
                if(!key.contains(token))return false;
            return true;
        }
    }

    static List<Profile> readIndex(Reader input) throws IOException {
        List<Profile> profiles=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        long expected=0;
        try(BufferedReader reader=new BufferedReader(input)){
            for(String line;(line=reader.readLine())!=null;){
                String[] row=line.split("\\t",-1);
                if(row.length!=6||!row[0].matches("[a-z0-9-]{1,64}")||row[1].isEmpty()||row[2].isEmpty()
                    ||!(row[3].equals("catalog")||row[3].equals("test"))||!seen.add(row[0]))
                    throw new IOException("Invalid AC index");
                Profile profile=new Profile(row);
                if(profile.offset!=expected||profile.length<1||profile.length>1024*1024)
                    throw new IOException("Invalid AC data range");
                expected+=profile.length;
                profiles.add(profile);
            }
        } catch(NumberFormatException e){throw new IOException("Invalid AC index number",e);}
        if(profiles.isEmpty())throw new IOException("Empty AC index");
        return Collections.unmodifiableList(profiles);
    }

    static Remote readRemote(InputStream pack, Profile p) throws IOException {
        try(InputStream in=pack){
            long remaining=p.offset;
            while(remaining>0){
                long skipped=in.skip(remaining);
                if(skipped<=0){
                    if(in.read()==-1)throw new EOFException("AC profile offset");
                    skipped=1;
                }
                remaining-=skipped;
            }
            byte[] data=new byte[p.length];
            new DataInputStream(in).readFully(data);
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(
                    new GZIPInputStream(new ByteArrayInputStream(data)),StandardCharsets.UTF_8))){
                return readRemote(reader);
            }
        }
    }

    private static Remote readRemote(BufferedReader reader) throws IOException {
        String[] header=Optional.ofNullable(reader.readLine()).orElse("").split("\\t",-1);
        if(header.length!=2||!header[0].equals("off")||!header[1].startsWith("raw:"))
            throw new IOException("Missing AC off frame");
        String[] warmup=Optional.ofNullable(reader.readLine()).orElse("").split("\\t",-1);
        if(warmup.length!=2||!warmup[0].equals("on")||!warmup[1].isEmpty()&&!warmup[1].startsWith("raw:"))
            throw new IOException("Invalid AC start frame");
        List<Setting> settings=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        try {
            for(String line;(line=reader.readLine())!=null;){
                String[] row=line.split("\\t",-1);
                if(row.length!=5||settings.size()>=9000||!Arrays.asList(MODES).contains(row[0])
                        ||!row[1].matches("[a-z0-9_+-]{1,28}")||!row[2].matches("[a-z0-9_+-]{1,28}")
                        ||!row[4].startsWith("raw:")||!seen.add(String.join("\t",Arrays.copyOf(row,4))))
                    throw new IOException("Invalid AC frame row");
                int temperature=Integer.parseInt(row[3]);
                if(temperature<50||temperature>450)throw new IOException("Invalid AC temperature");
                settings.add(new Setting(row[0], row[1], row[2], temperature, row[4]));
            }
        } catch(NumberFormatException e){throw new IOException("Invalid AC temperature",e);}
        if(settings.isEmpty())throw new IOException("Empty AC profile");
        return new Remote(header[1],warmup[1],Collections.unmodifiableList(settings));
    }

    static final class Setting {
        final String mode, fan, swing, signal;
        final int temperature;
        Setting(String mode,String fan,String swing,int temperature,String signal){
            this.mode=mode;this.fan=fan;this.swing=swing;this.temperature=temperature;this.signal=signal;
        }
        String value(int field){
            switch(field){case 0:return mode;case 1:return fan;case 2:return Integer.toString(temperature);case 3:return swing;
                default:throw new IllegalArgumentException("Invalid field");}
        }
    }

    static final class Remote {
        final String off, on;
        final List<Setting> settings;
        Remote(String off,String on,List<Setting> settings){this.off=off;this.on=on;this.settings=settings;}
        Setting initial(){return choose(null,0,modes().get(0));}
        private List<String> modes(){
            Set<String> all=new LinkedHashSet<>(Arrays.asList(MODES));
            Set<String> found=new HashSet<>();for(Setting row:settings)found.add(row.mode);
            all.retainAll(found);return new ArrayList<>(all);
        }
        List<String> options(Setting state,int field){
            if(field==0)return modes();
            Set<String> options=new HashSet<>();
            for(Setting row:settings)if(row.mode.equals(state.mode)
                    &&(field==1||row.fan.equals(state.fan))
                    &&(field!=3||row.temperature==state.temperature)) options.add(row.value(field));
            List<String> result=new ArrayList<>(options);
            if(field==2) result.sort(Comparator.comparingInt(Integer::parseInt));
            else result.sort(Comparator.<String>comparingInt(s->rank(s,field==1?FANS:SWINGS)).thenComparing(s->s));
            return result;
        }
        Setting choose(Setting current,int field,String value){
            Setting best=null;int bestScore=Integer.MAX_VALUE;
            for(Setting row:settings){
                if(!row.value(field).equals(value)||current!=null&&field!=0&&!row.mode.equals(current.mode)
                        ||current!=null&&field>=2&&!row.fan.equals(current.fan)
                        ||current!=null&&field==3&&row.temperature!=current.temperature)continue;
                int score=(current!=null&&current.fan.equals(row.fan)?0:10000+10*rank(row.fan,FANS))
                    +4*Math.abs(row.temperature-(current==null?240:current.temperature))
                    +(current!=null&&current.swing.equals(row.swing)?0:2+rank(row.swing,SWINGS));
                if(score<bestScore){bestScore=score;best=row;}
            }
            if(best==null)throw new IllegalArgumentException("Unsupported AC settings");
            return best;
        }
        private static int rank(String x,String[] order){
            int i=Arrays.asList(order).indexOf(x);return i<0?order.length:i;
        }
    }
}
