package com.remoteluno.app;

public final class PhoneModelTest {
    private static void check(String maker,String model,String name,String code){
        PhoneModel phone=PhoneModel.identify(maker,model);
        if(!name.equals(phone.name)||!code.equals(phone.code))
            throw new AssertionError(phone.name+" / "+phone.code);
    }
    public static void main(String[] args){
        check("Xiaomi","2511FPC34G","POCO X8 Pro","2511FPC34G");
        check(" poco "," 2511fpc34g ","POCO X8 Pro","2511FPC34G");
        check("Xiaomi","2511FPC34Z","Xiaomi 2511FPC34Z","");
        check("Infinix","2511FPC34G","Infinix 2511FPC34G","");
        check("Infinix","Infinix X6833B","Infinix X6833B","");
        check("Google","Pixel 9","Google Pixel 9","");
        check("unknown","unknown","Неизвестная модель","");
        check(null,"Pixel 9","Pixel 9","");
        check("Samsung",null,"Samsung","");
        System.out.println("OK: documented POCO X8 Pro SKU and fallback model names");
    }
}
