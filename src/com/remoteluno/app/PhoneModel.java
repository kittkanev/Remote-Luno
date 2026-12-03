package com.remoteluno.app;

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

    static PhoneModel identify(String manufacturer,String model){
        String maker=value(manufacturer), raw=value(model);
        // Official Xiaomi POCO X8 Pro user guide identifies this exact SKU:
        // https://www.mi.com/uk/support/user-guide-pdf/poco-x8-pro/
        if(("Xiaomi".equalsIgnoreCase(maker)||"POCO".equalsIgnoreCase(maker)) &&
            "2511FPC34G".equalsIgnoreCase(raw))
            return new PhoneModel("POCO X8 Pro","2511FPC34G");
        if(raw.isEmpty())return new PhoneModel(maker.isEmpty()?"Неизвестная модель":maker,"");
        boolean includesMaker=raw.equalsIgnoreCase(maker)||
            raw.regionMatches(true,0,maker+" ",0,maker.length()+1);
        return new PhoneModel(maker.isEmpty()||includesMaker?raw:maker+" "+raw,"");
    }
}
