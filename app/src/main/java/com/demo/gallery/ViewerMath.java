package com.demo.gallery;
final class ViewerMath {
    static float fit(float w,float h,float iw,float ih){return Math.min(w/iw,h/ih);}
    static float fill(float w,float h,float iw,float ih){return Math.max(w/iw,h/ih)/fit(w,h,iw,ih);}
    static float bound(float x,float size,float screen){float edge=Math.max(0,(size-screen)/2);return Math.max(-edge,Math.min(edge,x));}
    static int step(float dx,float width,float speed,int index,int count){
        if(Math.abs(dx)<.22f*width && !(Math.abs(speed)>width&&dx*speed>0))return 0;
        return dx<0&&index+1<count?1:dx>0&&index>0?-1:0;
    }
}
