package com.remoteluno.app;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.TextView;

final class Glass {
    private Glass(){}
    static RippleDrawable ripple(int radius,boolean warm){
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            warm?new int[]{0xffffc08f,0xffed8542}:new int[]{0x3affbb8b,0x17ff934a});
        g.setCornerRadius(radius);
        g.setStroke(Math.max(1,radius/15),warm?0xfffbc398:0x61ffb785);
        return new RippleDrawable(ColorStateList.valueOf(0x66ffbd90),g,null);
    }
    static void button(TextView b){
        float density=b.getResources().getDisplayMetrics().density;
        b.setMinHeight(Math.round(48*density));
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},
            new int[]{0xffa19a93,0xffffb783}));
        b.setBackground(ripple(Math.round(15*density),false));
    }
}
