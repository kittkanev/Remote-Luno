package com.remoteluno.app;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.widget.TextView;

final class Glass {
    private Glass(){}
    private static GradientDrawable surface(int radius, int stroke, int[] stops){
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,stops);
        g.setCornerRadius(radius);
        g.setStroke(Math.max(1,radius/16),stroke);
        return g;
    }
    static RippleDrawable ripple(int radius,boolean warm){
        StateListDrawable layers=new StateListDrawable();
        layers.addState(new int[]{-android.R.attr.state_enabled},
            surface(radius,0x33c6a691,new int[]{0x1af1d9ca,0x09ecad88,0x0ae7a278}));
        layers.addState(new int[]{android.R.attr.state_focused},
            surface(radius,0xb9ffd1af,new int[]{0x38ffe6d5,0x35ef995c,0x30dd8653}));
        layers.addState(new int[]{},
            warm?surface(radius,0xa7ffc398,new int[]{0x55ffdeca,0x32f69e68,0x43f48d4d}):
                 surface(radius,0x70e2ae90,new int[]{0x32fff1e5,0x20ddae92,0x29b67a5e}));
        GradientDrawable mask=new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(0x18ff9758),layers,mask);
    }
    static void button(TextView b){
        float density=b.getResources().getDisplayMetrics().density;
        b.setMinHeight(Math.round(48*density));
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
            new int[]{0xffa19a93,0xffffbd91}));
        b.setBackground(ripple(Math.round(15*density),false));
    }
}
