package com.demo.gallery;

/** Vertical thumb geometry, independent of grid density. */
final class FastTrack {
    float x,top,bottom,max,grab;
    boolean layout(int width,int header,int viewport,float dp,float extent){
        x=width-25*dp;
        top=header+36*dp;
        bottom=viewport-28*dp;
        max=extent-viewport;
        return max>0 && bottom>top && width>50*dp;
    }
    float center(float offset){return top+(bottom-top)*unit(offset/max);}
    boolean capture(float px,float py,float offset,float dp){
        float delta=py-center(offset);
        if(Math.abs(px-x)>24*dp || Math.abs(delta)>27*dp)return false;
        grab=delta;return true;
    }
    float position(float py){return max*unit((py-grab-top)/(bottom-top));}
    private static float unit(float f){return Math.max(0,Math.min(1,f));}
}
