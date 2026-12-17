package com.demo.gallery;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import android.view.animation.DecelerateInterpolator;
import java.util.*;
import java.text.SimpleDateFormat;
import java.util.concurrent.*;
import java.util.function.*;

/** Full-screen, local-only photo pager. The timeline remains underneath during dismissal. */
final class MediaViewer extends FrameLayout {
    private final Activity activity;
    private final List<PhotoInfo> data;
    private final IntConsumer done;
    private final ExecutorService worker=Executors.newFixedThreadPool(2);
    private final Map<Integer,Bitmap> pages=new HashMap<>(),thumbs=new HashMap<>();
    private final Set<Integer> busy=new HashSet<>(),smallBusy=new HashSet<>(),failed=new HashSet<>();
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final RectF box=new RectF();
    private final Path cut=new Path();
    private final Drawable[] icons;
    private final float dp;
    private final GestureDetector taps;
    private final ScaleGestureDetector pinch;
    private int index,mode;
    private boolean wasPinching;
    private float zoom=1,tx,ty,slide,drop,x0,y0,lx,ly,focusX,focusY;
    private boolean chrome=true,restore=true,closing,disposed,multiple,ratio;
    private String date,time,place="";
    private final Map<Integer,String> places=new HashMap<>();
    private final Runnable hideRatio=()->{ratio=false;invalidate();};
    private ValueAnimator anim;
    private VideoView video;
    private VelocityTracker speed;
    private final androidx.core.view.WindowInsetsControllerCompat system;
    MediaViewer(Activity a,List<PhotoInfo> data,int i,IntConsumer done){
        super(a);activity=a;this.data=data;this.done=done;dp=getResources().getDisplayMetrics().density;
        setWillNotDraw(false);setClickable(true);setFocusableInTouchMode(true);
        system=androidx.core.view.WindowCompat.getInsetsController(a.getWindow(),a.getWindow().getDecorView());
        system.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        int[] res={R.drawable.viewer_back,R.drawable.bar_more,R.drawable.viewer_share,R.drawable.viewer_favorites,R.drawable.viewer_edit,R.drawable.viewer_delete,R.drawable.viewer_details};
        icons=new Drawable[res.length];for(int n=0;n<res.length;n++){icons[n]=a.getDrawable(res[n]).mutate();icons[n].setTint(0xffeeeeee);}
        taps=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onSingleTapConfirmed(MotionEvent e){if(!closing&&!multiple&&video==null)single(e.getX(),e.getY());return true;}
            public boolean onDoubleTap(MotionEvent e){
                if(closing||video!=null||controls(e.getY())||data.get(index).video)return true;
                Bitmap b=pages.get(index);if(b==null)return true;
                float z=zoom>1.01f?1:ViewerMath.fill(getWidth(),getHeight(),b.getWidth(),b.getHeight());
                if(zoom<=1.01f&&z<1.03f)z=2;
                zoomTo(z,e.getX(),e.getY());return true;
            }
        });
        pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            public boolean onScaleBegin(ScaleGestureDetector g){
                if(data.get(index).video||!pages.containsKey(index)||closing)return false;
                wasPinching=true;cancelAnim();slide=drop=0;focusX=g.getFocusX();focusY=g.getFocusY();if(zoom==1)restore=chrome;bars(false);return true;
            }
            public boolean onScale(ScaleGestureDetector g){
                Bitmap b=pages.get(index);if(b==null)return false;
                float z=Math.min(Math.max(10,ViewerMath.fill(getWidth(),getHeight(),b.getWidth(),b.getHeight())),Math.max(1,zoom*g.getScaleFactor()));
                float x=g.getFocusX(),y=g.getFocusY();
                tx=x-getWidth()/2f+(tx-focusX+getWidth()/2f)*z/zoom;
                ty=y-getHeight()/2f+(ty-focusY+getHeight()/2f)*z/zoom;
                focusX=x;focusY=y;zoom=z;limit();showRatio();return true;
            }
            public void onScaleEnd(ScaleGestureDetector g){if(zoom<1.03f)zoomTo(1,getWidth()/2f,getHeight()/2f);}
        });
        pinch.setQuickScaleEnabled(false);select(i);
    }
    private void bars(boolean show){chrome=show;if(show)system.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());else system.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());invalidate();}
    private void showRatio(){ratio=true;removeCallbacks(hideRatio);postDelayed(hideRatio,900);invalidate();}
    private void select(int i){
        if(disposed)return;
        index=i;zoom=1;tx=ty=slide=drop=0;ratio=false;
        Date d=new Date(data.get(i).dateTaken);
        date=new SimpleDateFormat("yyyy年M月d日",Locale.CHINA).format(d);
        time=new SimpleDateFormat("HH:mm",Locale.CHINA).format(d);
        place=places.getOrDefault(i,"");
        pages.keySet().removeIf(k->Math.abs(k-i)>1);thumbs.keySet().removeIf(k->Math.abs(k-i)>12);
        for(int k:new int[]{i,i-1,i+1})load(k,false);
        for(int k=i-8;k<=i+8;k++)load(k,true);
        invalidate();
    }
    private void load(int k,boolean small){
        if(k<0||k>=data.size())return;
        Map<Integer,Bitmap> cache=small?thumbs:pages;Set<Integer> pending=small?smallBusy:busy;
        if(cache.containsKey(k)||!pending.add(k))return;
        PhotoInfo item=data.get(k);
        int edge=small?64:Math.min(3200,(int)Math.sqrt(Runtime.getRuntime().maxMemory()/28.0));
        worker.execute(()->{
            Bitmap b=small?JpegThumbs.get(activity).read(item,64):MediaBitmaps.read(activity.getApplicationContext(),item,edge,false);
            String loc=small?"":MediaBitmaps.localPlace(activity,item);
            activity.runOnUiThread(()->{
                pending.remove(k);if(disposed||Math.abs(k-index)>(small?12:1))return;
                if(b!=null)cache.put(k,b);
                if(!small){if(b==null)failed.add(k);places.put(k,loc);if(k==index)place=loc;}
                invalidate();
            });
        });
    }
    private void limit(){Bitmap b=pages.get(index);if(b==null)return;
        float scale=zoom*ViewerMath.fit(getWidth(),getHeight(),b.getWidth(),b.getHeight());
        tx=ViewerMath.bound(tx,b.getWidth()*scale,getWidth());ty=ViewerMath.bound(ty,b.getHeight()*scale,getHeight());
    }
    private void cancelAnim(){if(anim!=null){anim.removeAllUpdateListeners();anim.cancel();anim=null;}}
    private void tween(int ms,Consumer<Float> draw,Runnable finish){
        cancelAnim();anim=ValueAnimator.ofFloat(0,1);anim.setDuration(ms);anim.setInterpolator(new DecelerateInterpolator(1.7f));
        anim.addUpdateListener(a->{float t=(float)a.getAnimatedValue();draw.accept(t);invalidate();if(t>=1){anim=null;finish.run();}});anim.start();
    }
    private void zoomTo(float target,float x,float y){
        if(zoom==1&&target>1)restore=chrome;
        if(target>1)bars(false);
        float start=zoom,ox=tx,oy=ty,dx=x-getWidth()/2f,dy=y-getHeight()/2f;
        tween(255,t->{zoom=start+(target-start)*t;tx=dx+(ox-dx)*zoom/start;ty=dy+(oy-dy)*zoom/start;limit();showRatio();},()->{
            zoom=target;if(target==1){tx=ty=0;bars(restore);ratio=false;}
        });
    }
    private float top(){WindowInsets in=getRootWindowInsets();return Math.max(42*dp,(in==null?0:in.getSystemWindowInsetTop())+22*dp);}
    private float base(){WindowInsets in=getRootWindowInsets();return getHeight()-Math.max(34*dp,(in==null?0:in.getSystemWindowInsetBottom())+23*dp);}
    private boolean controls(float y){return chrome&&(y<top()+26*dp||y>base()-75*dp);}
    private float slot(int delta){return getWidth()/2f+(delta*25+Integer.signum(delta)*12)*dp;}
    private void single(float x,float y){
        if(chrome&&y<top()+26*dp){if(x<63*dp)close();return;}
        if(chrome&&y>base()-75*dp){if(Math.abs(y-base()+52*dp)<21*dp){
            for(int k=-8;k<=8;k++)if(Math.abs(x-slot(k))<13*dp&&index+k>=0&&index+k<data.size()){select(index+k);break;}
        }return;}
        if(data.get(index).video){play();return;}bars(!chrome);
    }
    private void play(){
        if(video!=null)return;VideoView v=new VideoView(activity);video=v;
        v.setMediaController(new MediaController(activity));v.setVideoURI(data.get(index).uri);
        v.setOnCompletionListener(m->stopVideo());v.setOnErrorListener((m,w,e)->{stopVideo();Toast.makeText(activity,"此视频无法播放",Toast.LENGTH_SHORT).show();return true;});
        addView(v,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));v.start();invalidate();
    }
    void pause(){if(video!=null)video.pause();}
    private void stopVideo(){if(video!=null){VideoView old=video;video=null;old.stopPlayback();removeView(old);invalidate();}}
    void close(){if(video!=null){stopVideo();return;}if(closing)return;closing=true;cancelAnim();bars(true);done.accept(index);}
    @Override protected void onDetachedFromWindow(){disposed=true;closing=true;cancelAnim();removeCallbacks(hideRatio);stopVideo();worker.shutdownNow();super.onDetachedFromWindow();}
    private void pill(Canvas c,float x,float y,float width,float height,int color){p.setColor(color);c.drawRoundRect(x-width/2,y-height/2,x+width/2,y+height/2,height/2,height/2,p);}
    private void text(Canvas c,String str,float x,float y,float size,int color,boolean center){
        p.setColor(color);p.setTextSize(size*dp);p.setTypeface(Typeface.create("sans-serif-medium",0));p.setTextAlign(center?Paint.Align.CENTER:Paint.Align.LEFT);c.drawText(str,x,y-(p.ascent()+p.descent())/2,p);
    }
    private void icon(Canvas c,int n,float x,float y){int r=Math.round(12*dp);Drawable d=icons[n];d.setBounds(Math.round(x)-r,Math.round(y)-r,Math.round(x)+r,Math.round(y)+r);d.draw(c);}
    private void page(Canvas c,int k,float x){
        if(k<0||k>=data.size())return;Bitmap b=pages.get(k);if(b==null)b=thumbs.get(k);
        float w=getWidth(),h=getHeight();
        if(b==null){text(c,failed.contains(k)?"无法读取预览":"加载中…",w/2+x,h/2,14,Color.GRAY,true);return;}
        boolean current=k==index;float f=ViewerMath.fit(w,h,b.getWidth(),b.getHeight())*(current?zoom:1);
        if(current)f*=1-.42f*Math.min(1,drop/(h*.5f));
        float cx=w/2+x+(current?tx:0),cy=h/2+(current?ty+drop:0),rx=f*b.getWidth()/2,ry=f*b.getHeight()/2;
        box.set(cx-rx,cy-ry,cx+rx,cy+ry);p.setColor(Color.WHITE);c.drawBitmap(b,null,box,p);
        if(data.get(k).video){pill(c,cx,cy,52*dp,52*dp,0xaa161616);text(c,"▶",cx,cy,23,Color.WHITE,true);}
    }
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight(),cx=w/2;
        if(video!=null){c.drawColor(Color.BLACK);return;}
        c.drawColor(Color.argb(Math.round(255*Math.max(0,1-drop/(h*.48f))),0,0,0));
        page(c,index,slide);if(slide!=0){int dir=slide<0?1:-1;page(c,index+dir,slide+dir*(w+12*dp));}
        if(drop>0)return;
        float t=top(),b=base();
        if(ratio){pill(c,w-38*dp,t,46*dp,24*dp,0xb6222222);text(c,String.format(Locale.US,"%.1f×",zoom),w-38*dp,t,12,Color.WHITE,true);}
        if(!chrome)return;
        for(int i=0;i<2;i++){float x=i==0?35*dp:w-35*dp;pill(c,x,t,39*dp,39*dp,0xe62c2c2c);icon(c,i,x,t);}
        int clip=c.save();c.clipRect(62*dp,0,w-58*dp,t+24*dp);
        text(c,place.isEmpty()?date:place,63*dp,t-8*dp,15,0xffeeeeee,false);
        text(c,place.isEmpty()?time:date+" "+time,63*dp,t+11*dp,12,0xff999999,false);c.restoreToCount(clip);
        float strip=b-52*dp;
        for(int k=-8;k<=8;k++){
            Bitmap bm=thumbs.get(index+k);if(bm==null)continue;float x=slot(k),rx=(k==0?16:10.5f)*dp,ry=16*dp;
            box.set(x-rx,strip-ry,x+rx,strip+ry);cut.rewind();cut.addRoundRect(box,3*dp,3*dp,Path.Direction.CW);
            int save=c.save();c.clipPath(cut);box.set(x-ry,strip-ry,x+ry,strip+ry);p.setColor(Color.WHITE);c.drawBitmap(bm,null,box,p);c.restoreToCount(save);
        }
        float bar=Math.min(147*dp,w-128*dp);pill(c,cx,b,bar,43*dp,0xed303030);
        for(int i=0;i<3;i++)icon(c,i+3,cx+(i-1)*bar*.31f,b);
        for(int i=0;i<2;i++){float x=i==0?37*dp:w-37*dp;pill(c,x,b,43*dp,43*dp,0xed303030);icon(c,i==0?2:6,x,b);}
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(closing)return true;
        if(video!=null){if(e.getActionMasked()==MotionEvent.ACTION_UP)stopVideo();return true;}
        int a=e.getActionMasked();float x=e.getX(),y=e.getY();
        if(a==MotionEvent.ACTION_DOWN){
            if(anim!=null){cancelAnim();slide=drop=0;limit();invalidate();}
            multiple=wasPinching=false;mode=0;x0=lx=x;y0=ly=y;speed=VelocityTracker.obtain();
        }
        if(speed!=null)speed.addMovement(e);
        if(e.getPointerCount()>1)multiple=true;
        pinch.onTouchEvent(e);taps.onTouchEvent(e);
        if(a==MotionEvent.ACTION_MOVE&&!multiple&&anim==null){
            float dx=x-x0,dy=y-y0;
            if(mode==0&&Math.hypot(dx,dy)>8*dp){
                if(chrome&&Math.abs(y0-base()+52*dp)<20*dp)mode=4;
                else if(zoom>1.001f)mode=3;
                else if(Math.abs(dx)>Math.abs(dy))mode=1;
                else if(dy>0)mode=2;
            }
            if(mode==1)slide=((dx>0&&index==0)||(dx<0&&index==data.size()-1))?dx*.22f:dx;
            if(mode==2)drop=Math.max(0,dy);
            if(mode==3){tx+=x-lx;ty+=y-ly;limit();}
            if(mode==4){int step=Math.round((x0-x)/(25*dp));if(step!=0){select(Math.max(0,Math.min(data.size()-1,index+step)));x0+=step*25*dp;}}
            lx=x;ly=y;invalidate();
        }
        if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){
            float vx=0,vy=0;if(speed!=null){speed.computeCurrentVelocity(1000);vx=speed.getXVelocity();vy=speed.getYVelocity();speed.recycle();speed=null;}
            boolean up=a==MotionEvent.ACTION_UP;
            if(!multiple&&mode==1){int step=up?ViewerMath.step(slide,getWidth(),vx,index,data.size()):0;
                float from=slide,to=-step*(getWidth()+12*dp);tween(190,t->slide=from+(to-from)*t,()->select(index+step));
            }else if(!multiple&&mode==2){boolean leave=up&&(drop>getHeight()*.17f||vy>950*dp);float from=drop,to=leave?getHeight()*.62f:0;
                tween(210,t->drop=from+(to-from)*t,()->{if(leave)close();});
            }else if(multiple){slide=drop=0;if(wasPinching&&zoom<=1&&anim==null)bars(restore);invalidate();}
        }
        return true;
    }
}
