package com.remoteluno.app;
import java.io.*;
import java.util.*;

final class Catalog {
    static final class Profile {
        final String category, brand, model, key, command, down, mute, up, search;
        Profile(String[] r){
            category=r[0]; brand=r[1]; model=r[2]; key=r[3]; command=r[4]; down=r[5]; mute=r[6]; up=r[7];
            search=(brand+" "+model+" "+categoryName(category)).toLowerCase(Locale.ROOT);
        }
        String title() {
            return model.toLowerCase(Locale.ROOT).startsWith(brand.toLowerCase(Locale.ROOT)) ? model : brand+" · "+model;
        }
    }
    static List<Profile> load(Reader source) throws IOException {
        List<Profile> result=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        try(BufferedReader reader=new BufferedReader(source)){
            String line;
            while((line=reader.readLine())!=null) {
                String[] r=line.split("\t",-1);
                if(r.length!=8 || !seen.add(r[3])) throw new IOException("Invalid catalog row");
                result.add(new Profile(r));
            }
        }
        return result;
    }
    static String categoryName(String c){
        switch(c){
            case "Projector": return "Проекторы";
            case "TVs": return "Телевизоры";
            case "Box": return "Приставки";
            case "DVD": return "DVD / Blu-ray";
            case "A_V_receiver": return "Аудиотехника";
            case "Fan": return "Вентиляторы";
            case "Air_Purifiers": return "Очистители воздуха";
            default:return c;
        }
    }
}
