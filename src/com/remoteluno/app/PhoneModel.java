package com.remoteluno.app;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

final class PhoneModel {
    final String name;
    final String code;

    private PhoneModel(String name,String code){
        this.name=name;
        this.code=code;
    }

    private static String value(String text){
        if(text==null)return "";
        String s=text.trim();
        return "unknown".equalsIgnoreCase(s)?"":s;
    }
    private static String key(String text){
        return Normalizer.normalize(value(text),Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    static PhoneModel identify(String manufacturer,String model){
        String maker=value(manufacturer), raw=value(model);
        // Official Xiaomi guide lists this exact SKU as POCO X8 Pro.
        if(("Xiaomi".equalsIgnoreCase(maker)||"POCO".equalsIgnoreCase(maker)) &&
            "2511FPC34G".equalsIgnoreCase(raw))
            return new PhoneModel("POCO X8 Pro","2511FPC34G");
        if(raw.isEmpty())return new PhoneModel(maker.isEmpty()?"Неизвестная модель":maker,"");
        boolean includesMaker=raw.equalsIgnoreCase(maker)||
            raw.regionMatches(true,0,maker+" ",0,maker.length()+1);
        return new PhoneModel(maker.isEmpty()||includesMaker?raw:maker+" "+raw,"");
    }

    static PhoneModel identify(String brand,String manufacturer,String device,String model,InputStream index)
            throws IOException {
        String raw=value(model), brandKey=key(brand), makerKey=key(manufacturer), deviceKey=key(device);
        PhoneModel fallback=identify(manufacturer,raw);
        if(raw.isEmpty() || index==null)return fallback;
        String rawKey=key(raw);
        String selected=null;
        int best=0;
        boolean ambiguous=false;
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new GZIPInputStream(index),StandardCharsets.UTF_8))){
            if(!"brand\tdevice\tmodel\tname".equals(in.readLine()))throw new IOException("Unexpected phone index");
            for(String line;(line=in.readLine())!=null;){
                String[] row=line.split("\\t",-1);
                if(row.length!=4 || !key(row[2]).equals(rawKey) || value(row[3]).isEmpty())continue;
                String retail=key(row[0]), unit=key(row[1]);
                boolean brandMatch=!brandKey.isEmpty()&&brandKey.equals(retail);
                boolean makerMatch=!makerKey.isEmpty()&&makerKey.equals(retail);
                boolean deviceMatch=!deviceKey.isEmpty()&&deviceKey.equals(unit);
                // Reject conflicting hardware codenames, not merely lower their rank.
                if(!deviceKey.isEmpty()&&!unit.isEmpty()&&!deviceMatch)continue;
                if(!brandMatch&&!makerMatch)continue;
                int score=(deviceMatch?4:0)+(brandMatch?2:1);
                if(score>best){
                    best=score;selected=row[3];ambiguous=false;
                }else if(score==best&&!selected.equalsIgnoreCase(row[3]))ambiguous=true;
            }
        }
        // Never present a guess as a catalog name.
        if(best==0||ambiguous)return fallback;
        return new PhoneModel(selected,raw.equalsIgnoreCase(selected)?"":raw);
    }
}
