package com.demo.gallery;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.OverScroller;


import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Continuous pinch with a shared, photo-relative grid. */
public class TimelineCanvasView extends View {

    public interface RangeListener { void onRange(int first, int last); }
    public interface TapListener { void onTapped(int index, PhotoInfo p); }

    // 系统相册 sg10 的 morph 缓动曲线（原样照抄）：快出慢进
    private static final android.view.animation.PathInterpolator EASE_MORPH =
            new android.view.animation.PathInterpolator(0.17f, 0.17f, 0.1f, 1.0f);
    private static final int[] FLAGS = ZoomGrid.FLAGS;
    private static final float C_CLAMP_MIN = 1.6f, C_CLAMP_MAX = 55f;

    private final List<PhotoInfo> photos = new ArrayList<>();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint placeholderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int gap;
    private final float density;

    private float C = 5f;             // 原始值（flag 轴上的连续坐标，可越界）
    private float offset = 0f;

    // 位图
    private final VisibleThumbs<PhotoInfo,Bitmap> holders=new VisibleThumbs<>(Bitmap::getAllocationByteCount);
    private final java.util.HashSet<PhotoInfo> pending=new java.util.HashSet<>();
    private final HashMap<PhotoInfo,Long> failed=new HashMap<>();
    private final JpegThumbs jpeg;
    private final java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(2);
    private volatile int epoch;
    private int frameTier,drawMisses;
    private final Rect srcRect = new Rect();
    private final android.graphics.RectF dstRect = new android.graphics.RectF();

    // 手势
    private ScaleGestureDetector scale;
    private VelocityTracker vt;
    private OverScroller scroller;
    private Runnable flingFrame;
    private float lastY = -1;
    private boolean dragging;
    private float downX, downY;
    private long downTime;

    private RangeListener rangeListener;
    private TapListener tapListener;
    private int lastFirst = -1, lastLast = -1;

    public TimelineCanvasView(Context context) { this(context, null); }
    public TimelineCanvasView(Context context, AttributeSet attrs) { this(context, attrs, 0); }

    public TimelineCanvasView(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
        density = context.getResources().getDisplayMetrics().density;
        gap=grid.gap=Math.max(1,Math.round(.86f*density));
        jpeg=JpegThumbs.get(context);
        setBackgroundColor(0xff000000);grid.footer=Math.round(86*density);
        initGestures();
    }

    public void setRangeListener(RangeListener l) { this.rangeListener = l; }
    public void setTapListener(TapListener l) { this.tapListener = l; }

    public void setPhotos(List<PhotoInfo> list) {
        cancelZoom(); stopFling(); zooming=false; C=FLAGS[ZoomGrid.nearest(C)];
        if(scrub!=null)scrub.reset();
        epoch++;holders.clear();pending.clear();failed.clear();
        photos.clear();
        photos.addAll(list);
        int videos=0;for(PhotoInfo item:list)if(item.video)videos++;
        summary=(list.size()-videos)+" 张照片、"+videos+" 个视频";
        lastFirst=lastLast=-1;initial=true;offset=0;
        invalidate();
        postRange();
    }

    private final Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);
    private String summary="";
    private boolean initial;
    private android.widget.TextView subtitle;
    private android.animation.ValueAnimator rebound;
    private float maximum(){return Math.max(0,blendedTotalH()-viewport());}
    private float gridEnd(){return blendedTotalH()-grid.footer;}
    private void spring(){
        float goal=clamp(offset,0,maximum());if(goal==offset)return;
        if(rebound!=null)rebound.cancel();
        rebound=android.animation.ValueAnimator.ofFloat(offset,goal);rebound.setDuration(230);
        rebound.setInterpolator(new android.view.animation.DecelerateInterpolator(2));
        rebound.addUpdateListener(a->{offset=(float)a.getAnimatedValue();invalidate();});rebound.start();
    }
    void revealItem(int index){
        int c=(int)C;float p=pitchOf(C),y=grid.inset+ZoomGrid.row(index,photos.size(),c)*p-offset;
        if(y<grid.inset||y+p>viewport())offset=clamp(offset+y-(viewport()+grid.inset-p)/2,0,maximum());
        invalidate();
    }
    private DateScrubber scrub;
    private GlassBars bars;
    private int bottomSpace;
    void setBars(View header,android.view.ViewGroup nav){
        bars=new GlassBars(header,nav);
        scrub=new DateScrubber(this,header,nav,density);
        subtitle=header.findViewById(R.id.subtitle);
        header.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int old=grid.inset;grid.inset=b+Math.round(4*density);
            if(offset>0)offset=clamp(offset+grid.inset-old,0,maximum());invalidate();
        });
        nav.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            bottomSpace=Math.max(0,getHeight()-t+Math.round(8*density));
            offset=clamp(offset,0,Math.max(0,blendedTotalH()-viewport()));
            invalidate();
        });
    }
    private int viewport(){return Math.max(1,getHeight()-bottomSpace);}
    private final ZoomGrid grid = new ZoomGrid();
    private boolean zooming, multi;
    private float fx,fy,u,v,release;
    private int anchor;
    private float pitchOf(float c){return (getWidth()+gap)/c;}
    private float blendedTotalH(){return grid.inset+grid.footer+(float)Math.ceil(photos.size()/C)*pitchOf(C)-gap;}
    private static float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(x,hi));}
    private void layoutGrid(){
        if(zooming) grid.update(C,getWidth(),viewport(),photos.size(),anchor,fx,fy,u,v,release);
        else {
            grid.update(C,getWidth(),viewport(),photos.size(),0,0,0,0,0,1);
            grid.y=grid.inset-offset;
        }
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        if(getWidth()==0||getHeight()==0)return;
        if(photos.isEmpty()){
            if(bars!=null){bars.begin(canvas,getWidth(),getHeight());bars.draw(canvas);}
            return;
        }
        if(initial&&grid.inset>0&&bottomSpace>0){initial=false;offset=Math.max(0,maximum()-grid.footer);}
        layoutGrid();
        if(subtitle!=null){int color=grid.y>=grid.inset-1&&!zooming?0xff888888:0xffffffff;if(subtitle.getCurrentTextColor()!=color)subtitle.setTextColor(color);}
        if(bars!=null)bars.begin(canvas,getWidth(),getHeight());
        float p=grid.pitch, cell=p-gap;
        int n=photos.size(), first=n,last=-1,tier=VisibleThumbs.tier(C);
        frameTier=tier;holders.begin();drawMisses=0;
        int left=(int)Math.floor(-grid.x/p),top=(int)Math.floor(-grid.y/p);
        visibleStart=zooming?0:Math.max(0,top*(int)C-ZoomGrid.pad(n,(int)C));
        visibleEnd=zooming?Integer.MAX_VALUE:visibleStart+((int)Math.ceil(getHeight()/p)+2)*(int)C;
        float blend=grid.t*grid.t*(3-2*grid.t);
        for(int r=top;grid.y+r*p<getHeight();r++){
            for(int col=left;grid.x+col*p<getWidth();col++){
                int a=grid.index(col,r,grid.a,n),b=grid.index(col,r,grid.b,n);
                if(a<0 && b<0)continue;
                float x=grid.x+col*p,y=grid.y+r*p;
                dstRect.set(x,y,x+cell,y+cell);
                if(a>=0) tile(canvas,a,tier,255);
                if(b>=0 && b!=a)tile(canvas,b,tier,a<0?255:Math.round(255*blend));
                int k=(blend<.5f && a>=0)||b<0?a:b;
                if(!zooming&&C<=5&&photos.get(k).video){
                    String duration=photos.get(k).duration;label.setTextSize(9*density);label.setTextAlign(Paint.Align.LEFT);
                    float l=x+5*density,bt=y+cell-5*density;
                    label.setColor(0x99000000);canvas.drawRoundRect(l,bt-16*density,l+label.measureText(duration)+10*density,bt,8*density,8*density,label);
                    label.setColor(0xffffffff);canvas.drawText(duration,l+5*density,bt-5*density,label);
                }
                first=Math.min(first,k);last=Math.max(last,k);
            }
        }
        holders.end();
        if(!zooming&&drawMisses==0&&pending.isEmpty()&&last>=0){
            int stride=(int)C;
            for(int k=1;k<=stride;k++){
                prefetch(last+k,tier);prefetch(first-k,tier);
            }
        }
        if(bars!=null)bars.draw(canvas);
        if(!zooming&&gridEnd()-offset+40*density<=viewport()){
            label.setTextAlign(Paint.Align.CENTER);label.setTextSize(13*density);label.setColor(0xff898989);
            canvas.drawText(summary,getWidth()/2f,gridEnd()-offset+36*density,label);
        }
        if(last>=0) {
            report(first,last);
            if(scrub!=null&&!zooming) scrub.draw(canvas,viewport(),blendedTotalH(),offset,photos.get(first).dateTaken);
        }
    }
    private void tile(Canvas canvas,int i,int tier,int alpha){
        if(alpha==0)return;
        PhotoInfo info=photos.get(i);
        Bitmap b=holders.visit(info);
        if(b==null||(!zooming&&b.getWidth()!=tier)){
            drawMisses++;
            requestDecode(info,zooming?64:tier,i,false);
        }
        if(b!=null){
            paint.setAlpha(alpha);
            canvas.drawBitmap(b,null,dstRect,paint);
            if(bars!=null)bars.sample(b,dstRect,paint);
        }else{
            placeholderPaint.setColor(info.seedColor);
            placeholderPaint.setAlpha(alpha);
            canvas.drawRect(dstRect,placeholderPaint);
            if(bars!=null)bars.sample(null,dstRect,placeholderPaint);
        }
    }

    private void cancelZoom(){if(cAnimator!=null)cAnimator.cancel();}
    private void pin(float x,float y){
        cancelZoom();stopFling();layoutGrid();
        int cols=grid.t<.5f?grid.a:grid.b;
        int dx=(int)Math.floor((x-grid.x)/grid.pitch),dy=(int)Math.floor((y-grid.y)/grid.pitch);
        int n=photos.size(),base=grid.id+ZoomGrid.pad(n,cols);
        int col=(int)clamp(base%cols+dx,0,cols-1);
        anchor=(int)clamp((base/cols+dy)*cols+col-ZoomGrid.pad(n,cols),0,n-1);
        fx=x;fy=y;
        u=(x-grid.x)/grid.pitch-(ZoomGrid.col(anchor,n,cols)-base%cols);
        v=(y-grid.y)/grid.pitch-(ZoomGrid.row(anchor,n,cols)-base/cols);
        release=0;zooming=true;
    }

    // UI thread owns both the visible set and in-flight markers. Workers only decode.
    private volatile int visibleStart,visibleEnd=Integer.MAX_VALUE;
    private void prefetch(int i,int tier){
        if(i<0||i>=photos.size())return;
        PhotoInfo item=photos.get(i);
        if(!holders.current.containsKey(item)&&!holders.history.containsKey(item))requestDecode(item,tier,i,true);
    }
    private void requestDecode(PhotoInfo item,int tier,int i,boolean preload){
        int generation=epoch;
        if(pool.isShutdown()||pending.size()>=64||failed.getOrDefault(item,0L)>android.os.SystemClock.uptimeMillis()||!pending.add(item))return;
        pool.execute(()->{
            Bitmap result=null;
            boolean load=generation==epoch&&(preload||(i>=visibleStart&&i<=visibleEnd));
            try{if(load)result=jpeg.read(item,tier);}catch(RuntimeException bad){android.util.Log.w("GalleryThumb","Thumbnail unavailable");}
            Bitmap ready=result;
            post(()->{
                if(generation!=epoch)return;
                if(ready!=null){
                    if(!holders.seen.contains(item)||frameTier==tier||!holders.current.containsKey(item))holders.put(item,ready);
                    failed.remove(item);
                }else if(load)failed.put(item,android.os.SystemClock.uptimeMillis()+5000);
                pending.remove(item);
                if(!preload||holders.seen.contains(item)||drawMisses>0)postInvalidateOnAnimation();
            });
        });
    }

    // ---------- 滚动 ----------

    private void scrollByUser(int dy) {
        int max = Math.max((int) blendedTotalH() - viewport(), 0);
        float raw=offset+dy,edge=clamp(raw,0,max),extra=raw-edge;
        if(extra!=0){float prev=offset-clamp(offset,0,max);extra=prev+(extra-prev)*.42f/(1+Math.abs(prev)/(28*density));}
        offset=edge+clamp(extra,-55*density,55*density);
        if(scrub!=null)scrub.reveal();
        invalidate();
        postRange();
    }

    private void fling(float vy) {
        stopFling();
        OverScroller sc = new OverScroller(getContext());
        scroller = sc;
        int max = Math.max((int) blendedTotalH() - viewport(), 0);
        // 内容位置 = contentY - offset，手指向上(vy<0)内容继续上移 → offset 增大 → 取 -vy
        sc.fling(0, (int) offset, 0, (int) (-vy), 0, 0, 0, max, 0, 0);
        sc.forceFinished(false);
        final float[] last = {sc.getCurrY()};
        flingFrame = new Runnable() {
            @Override
            public void run() {
                if (sc.isFinished()) { flingFrame = null; return; }
                sc.computeScrollOffset();
                float cur = sc.getCurrY();
                float dy = cur - last[0];
                last[0] = cur;
                offset = cur;
                if (dy != 0) { if(scrub!=null)scrub.reveal(); invalidate(); postRange(); }
                postOnAnimation(this);
            }
        };
        postOnAnimation(flingFrame);
    }

    private void stopFling() {
        if (flingFrame != null) { removeCallbacks(flingFrame); flingFrame = null; }
        if (scroller != null) scroller.abortAnimation();
    }

    // ---------- 手势 ----------

    private TimelineCanvasView initGestures() {
        scale = new ScaleGestureDetector(getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector d) {
                if(photos.isEmpty()||getWidth()==0)return false;
                pin(d.getFocusX(),d.getFocusY());
                lastY=-1;dragging=false;multi=true;
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector d) {
                if(!zooming)return false;
                float factor=d.getScaleFactor();
                if(factor>0 && Float.isFinite(factor)) C=clamp(C/factor,C_CLAMP_MIN,C_CLAMP_MAX);
                fx=d.getFocusX();fy=d.getFocusY();
                invalidate();
                postRange();
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector d) {
                settleToNearestFlag();
            }
        });
        return this;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if(ev.getActionMasked()==MotionEvent.ACTION_DOWN&&rebound!=null)rebound.cancel();
        if(scrub!=null&&scrub.touch(ev,!zooming&&!photos.isEmpty(),viewport(),blendedTotalH(),offset)){
            if(ev.getActionMasked()==MotionEvent.ACTION_DOWN)stopFling();
            if(scrub.active()&&ev.getActionMasked()==MotionEvent.ACTION_MOVE){
                offset=scrub.move(ev,offset);postRange();postInvalidateOnAnimation();
            }
            return true;
        }
        if(ev.getActionMasked()==MotionEvent.ACTION_DOWN) multi=zooming;
        if(ev.getPointerCount()>1) multi=true;
        scale.onTouchEvent(ev);
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(ev);
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                stopFling();
                downX = ev.getX();
                downY = ev.getY();
                downTime = android.os.SystemClock.uptimeMillis();
                lastY = ev.getY();
                dragging = false;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                lastY = -1;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!multi && lastY >= 0) {
                    float dy = lastY - ev.getY();
                    lastY = ev.getY();
                    if (!dragging && (scale == null || !scale.isInProgress())) {
                        float moved = Math.abs(ev.getX() - downX) + Math.abs(ev.getY() - downY);
                        if (moved > 8 * density) dragging = true;
                    }
                    if (dragging) scrollByUser(Math.round(dy));
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                stopFling();
                boolean isTap = !multi && action==MotionEvent.ACTION_UP && !dragging
                        && Math.abs(ev.getX() - downX) < 12 * density
                        && Math.abs(ev.getY() - downY) < 12 * density
                        && android.os.SystemClock.uptimeMillis() - downTime < 300;
                if(!multi&&(offset<0||offset>maximum()))spring();
                else if (isTap) handleTap(ev.getX(), ev.getY());
                else if (!multi && action==MotionEvent.ACTION_UP && dragging && vt != null) {
                    vt.computeCurrentVelocity(1000, 15000);
                    float vy = vt.getYVelocity();
                    if (Math.abs(vy) > 600) fling(vy);
                }
                if (vt != null) { vt.recycle(); vt = null; }
                dragging = false;
                lastY = -1;
                return true;
            default:
                return false;
        }
    }

    private void handleTap(float x, float y) {
        float C = this.C;
        float pitch = pitchOf(C);
        int row = (int)Math.floor((y+offset-grid.inset)/pitch);
        float colF = x / pitch;
        int idx = (int) (row * C + colF)-ZoomGrid.pad(photos.size(),(int)C);
        if (row < 0 || colF < 0 || idx < 0 || idx >= photos.size()) return;
        if (tapListener != null) tapListener.onTapped(idx, photos.get(idx));
    }

    // ---------- 落档 / 步进 ----------

    private android.animation.ValueAnimator cAnimator;
    private void settleToNearestFlag(){
        if(zooming)animateC(FLAGS[ZoomGrid.nearest(C)],240);
    }
    public void stepFlag(){
        if((scrub!=null&&scrub.active())||photos.isEmpty()||getWidth()==0||scale.isInProgress())return;
        pin(getWidth()/2f,getHeight()/2f);
        animateC(FLAGS[(ZoomGrid.nearest(C)+1)%FLAGS.length],340);
    }
    private void animateC(float target,long duration){
        cancelZoom();
        final float from=C;
        cAnimator=android.animation.ValueAnimator.ofFloat(0,1);
        cAnimator.setDuration(duration);
        cAnimator.setInterpolator(EASE_MORPH);
        cAnimator.addUpdateListener(anim->{
            release=(float)anim.getAnimatedValue();
            C=from*(float)Math.pow(target/from,release);
            if(release>=1){
                C=target;layoutGrid();
                offset=clamp(grid.inset+ZoomGrid.row(anchor,photos.size(),(int)target)*grid.pitch-grid.y,0,maximum());
                zooming=false;
            }
            invalidate();
        });
        cAnimator.start();
    }

    @Override protected void onDetachedFromWindow(){
        if(scrub!=null)scrub.reset();
        stopFling();cancelZoom();if(rebound!=null)rebound.cancel();epoch++;pool.shutdownNow();holders.clear();super.onDetachedFromWindow();
    }
    public float getColumns() { return C; }

    // ---------- 日期范围上报 ----------

    private void postRange() {
        if(zooming||photos.isEmpty()||getWidth()==0||getHeight()==0)return;
        float pitch=pitchOf(C);
        int cols=(int)C,n=photos.size(),pad=ZoomGrid.pad(n,cols);
        int first=Math.max(0,Math.min(n-1,(int)Math.floor((offset-grid.inset)/pitch)*cols-pad));
        int last=Math.max(first,Math.min(n-1,(int)Math.ceil((offset-grid.inset+getHeight())/pitch)*cols-pad-1));
        report(first,last);
    }
    private void report(int first,int last){
        if(rangeListener==null)return;
        if (first != lastFirst || last != lastLast) {
            lastFirst = first;
            lastLast = last;
            rangeListener.onRange(first, last);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        offset = (float) clamp(offset, 0, Math.max(blendedTotalH() - viewport(), 0));
    }
}
