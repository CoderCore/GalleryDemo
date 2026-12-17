package com.demo.gallery;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.*;
import java.text.SimpleDateFormat;
import java.util.Locale;

final class DateScrubber {
    private final View host,header,nav;
    private final FastTrack track=new FastTrack();
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable arrows;
    private final float dp;
    private final SimpleDateFormat format=new SimpleDateFormat("yyyy年M月d日",Locale.CHINA);
    private long stamp=Long.MIN_VALUE,until;
    private String label="";
    private int pointer=-1;
    private boolean owns;
    private final Runnable fade;
    DateScrubber(View host,View header,View nav,float density){
        this.host=host;this.header=header;this.nav=nav;dp=density;
        arrows=host.getContext().getDrawable(R.drawable.gallery_fast_arrows).mutate();
        p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        fade=host::invalidate;
    }
    boolean active(){return pointer!=-1;}
    void reveal(){
        long now=SystemClock.uptimeMillis();
        if(until<=now+1350){host.removeCallbacks(fade);until=now+1600;host.postDelayed(fade,1600);}
    }
    private void chrome(float alpha){
        for(View v:new View[]{header,nav})v.animate().alpha(alpha).setDuration(150).setUpdateListener(a->host.invalidate()).start();
    }
    private void release(){
        if(active()){
            pointer=-1;chrome(1);until=0;reveal();host.invalidate();
            if(host.getParent()!=null)host.getParent().requestDisallowInterceptTouchEvent(false);
        }
    }
    void reset(){release();owns=false;until=0;host.removeCallbacks(fade);}
    private boolean layout(int viewport,float extent){return track.layout(host.getWidth(),header.getBottom(),viewport,dp,extent);}
    boolean touch(MotionEvent e,boolean enabled,int viewport,float extent,float offset){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            if(owns)reset();
            if(!enabled||SystemClock.uptimeMillis()>=until+200||until==0||!layout(viewport,extent)
                ||!track.capture(e.getX(),e.getY(),offset,dp))return false;
            owns=true;pointer=e.getPointerId(0);host.removeCallbacks(fade);
            host.getParent().requestDisallowInterceptTouchEvent(true);chrome(0);host.invalidate();
        }
        if(!owns)return false;
        if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP){release();owns=false;}
        else if(action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(e.getActionIndex())==pointer)release();
        return true;
    }
    float move(MotionEvent event,float old){
        int i=event.findPointerIndex(pointer);return i<0?old:track.position(event.getY(i));
    }
    void draw(Canvas c,int viewport,float extent,float offset,long time){
        long remaining=until-SystemClock.uptimeMillis();
        if(!active()&&(until==0||remaining<=-200))return;
        if(!layout(viewport,extent))return;
        int alpha=active()?255:Math.min(255,Math.round(255*(1+remaining/200f)));
        if(alpha<255)host.postInvalidateOnAnimation();
        float x=track.x,y=track.center(offset),s=active()?1.24f:1f;
        p.setColor(0xff201e21);p.setAlpha(alpha);
        float rx=13*dp*s,ry=20*dp*s;
        c.drawRoundRect(x-rx,y-ry,x+rx,y+ry,rx,rx,p);
        arrows.setAlpha(alpha);arrows.setBounds(Math.round(x-4*s*dp),Math.round(y-8.5f*s*dp),Math.round(x+4*s*dp),Math.round(y+8.5f*s*dp));arrows.draw(c);
        if(!active()||time<=0)return;
        if(stamp!=time){stamp=time;label=format.format(new java.util.Date(time));}
        float right=x-rx-19*dp,available=right-8*dp;
        if(available<68*dp)return;
        p.setTextSize(16*dp);float text=p.measureText(label);
        if(text>available-28*dp)p.setTextSize(16*dp*(available-28*dp)/text);
        float left=right-p.measureText(label)-28*dp;
        c.drawRoundRect(left,y-19*dp,right,y+19*dp,19*dp,19*dp,p);
        p.setColor(Color.WHITE);c.drawText(label,(left+right)/2,y-(p.ascent()+p.descent())/2,p);
    }
}
