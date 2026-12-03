package com.remoteluno.app;

import java.net.URI;
import java.util.regex.*;

final class UpdatePolicy {
    private static final Pattern SEMVER=Pattern.compile("v?(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})\\.(0|[1-9][0-9]{0,5})");
    static String version(String tag){
        Matcher m=SEMVER.matcher(tag);
        if(!m.matches())throw new IllegalArgumentException("Неверная версия релиза");
        return m.group(1)+"."+m.group(2)+"."+m.group(3);
    }
    static boolean newer(String candidate,String current){
        String[] a=version(candidate).split("\\."),b=version(current).split("\\.");
        for(int i=0;i<3;i++){int d=Integer.parseInt(a[i])-Integer.parseInt(b[i]);if(d!=0)return d>0;}
        return false;
    }
    static boolean allowedAssetCdn(URI uri){
        if(!"https".equals(uri.getScheme())||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null||
            (uri.getPort()!=-1&&uri.getPort()!=443))return false;
        String host=uri.getHost();
        return "release-assets.githubusercontent.com".equals(host)||
            "objects.githubusercontent.com".equals(host)||"github-releases.githubusercontent.com".equals(host);
    }
    static String apkName(String version){return "Remote-Luno-"+version(version)+".apk";}
}
