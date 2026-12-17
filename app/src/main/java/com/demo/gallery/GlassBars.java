package com.demo.gallery;

import android.graphics.*;
import android.view.View;
import android.view.ViewGroup;

/** Capture only the two edge strips while the grid paints. No window readback. */
final class GlassBars {
    private final Strip top=new Strip(), bottom=new Strip();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final RectF bounds=new RectF();
    private final EdgeMask toolbarCircle=new EdgeMask(), circle=new EdgeMask(), capsule=new EdgeMask();
    private final float dp;
    private final View header,search,more;
    private final ViewGroup nav;
    private Shader mask,shade,foot;
    private int end,base,height;
    private static final PorterDuffXfermode IN=new PorterDuffXfermode(PorterDuff.Mode.DST_IN);
    GlassBars(View header,ViewGroup nav){
        this.header=header;this.nav=nav;
        search=header.findViewById(R.id.btn_search);more=header.findViewById(R.id.bar_more);
        dp=nav.getResources().getDisplayMetrics().density;
    }
    private GpuStrip gpu;
    private boolean hardware;
    private int topEnd;
    void begin(Canvas target,int w,int h){
        int e=Math.min(h,Math.max(search.getBottom(),more.getBottom())+header.getTop()+Math.round(21*dp));
        int b=Math.max(0,nav.getTop()-Math.round(28*dp));
        if(mask==null||e!=end||base!=b||height!=h){
            end=e;base=b;height=h;
            mask=new LinearGradient(0,0,0,end,new int[]{0xff000000,0xff000000,0xcb000000,0},new float[]{0,.42f,.72f,1},Shader.TileMode.CLAMP);
            shade=new LinearGradient(0,0,0,end,new int[]{0x53000000,0x31000000,0},new float[]{0,.65f,1},Shader.TileMode.CLAMP);
            foot=new LinearGradient(0,base,0,h,0,0xa8000000,Shader.TileMode.CLAMP);
        }
        // Include neighboring rows below the fade, so the blur kernel never samples a moving cutoff.
        topEnd=Math.min(h,end+Math.round(32*dp));
        hardware=android.os.Build.VERSION.SDK_INT>=31 && target.isHardwareAccelerated();
        if(hardware){
            if(gpu==null)gpu=new GpuStrip(dp);
            gpu.begin(w,topEnd);
        }else top.start(w,0,topEnd,Math.max(1,dp));
        bottom.start(w,base,h,dp*3.2f);
    }
    void sample(Bitmap image,RectF rect,Paint p){
        if(rect.top<topEnd){
            if(hardware)gpu.add(image,rect,p);else top.add(image,rect,p);
        }
        if(rect.bottom>base)bottom.add(image,rect,p);
    }
    void draw(Canvas c){
        int w=c.getWidth();
        if(!hardware)top.blur();
        bottom.blur();
        int save=c.saveLayer(0,0,w,end,null);
        c.clipRect(0,0,w,end);
        if(hardware)gpu.finish(c);else c.drawBitmap(top.bitmap,null,top.rect,paint);
        paint.setShader(mask);paint.setXfermode(IN);c.drawRect(0,0,w,end,paint);
        paint.setXfermode(null);c.restoreToCount(save);
        paint.setShader(shade);c.drawRect(0,0,w,end,paint);
        paint.setShader(foot);c.drawRect(0,base,w,height,paint);paint.setShader(null);
        // Reuse the full-strength blurred header, not the faded image behind the controls.
        if(header.getAlpha()>0)drawButton(c,search,header,toolbarCircle,true);
        if(header.getAlpha()>0)drawButton(c,more,header,toolbarCircle,true);
        for(int i=0;nav.getAlpha()>0&&i<nav.getChildCount();i++){
            View child=nav.getChildAt(i);
            drawButton(c,child,nav,child.getWidth()==child.getHeight()?circle:capsule,false);
        }
    }
    private void drawButton(Canvas c,View child,View parent,EdgeMask edge,boolean upper){
        if(child.getVisibility()!=View.VISIBLE||child.getWidth()==0||child.getHeight()==0)return;
        bounds.set(child.getLeft(),child.getTop(),child.getRight(),child.getBottom());
        bounds.offset(parent.getLeft(),parent.getTop());
        Bitmap alpha=edge.get(child.getWidth(),child.getHeight(),2.5f*dp);
        int layer=c.saveLayerAlpha(bounds,Math.round(parent.getAlpha()*255));
        c.clipRect(bounds);
        if(upper){
            if(hardware)gpu.replay(c);else c.drawBitmap(top.bitmap,null,top.rect,paint);
        }else c.drawBitmap(bottom.bitmap,null,bottom.rect,paint);
        c.drawColor(upper?0xb2212022:0xa91c1b1e);
        c.drawBitmap(edge.shade,null,bounds,paint);
        paint.setXfermode(IN);
        c.drawBitmap(alpha,null,bounds,paint);
        paint.setXfermode(null);
        c.restoreToCount(layer);
    }
    // Approximate COUI capsule material: independent antialiasing and subtle inner shade.
    static final class EdgeMask {
        private Bitmap bitmap,shade;
        Bitmap get(int width,int height,float edgeWidth){
            int w=Math.max(1,width),h=Math.max(1,height);
            if(bitmap!=null && bitmap.getWidth()==w && bitmap.getHeight()==h)return bitmap;
            int[] pixels=new int[w*h],shadow=new int[w*h];
            float radius=Math.min(w,h)*.5f;
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                float dx=Math.max(0,Math.abs(x+.5f-w*.5f)-(w*.5f-radius));
                float dy=Math.max(0,Math.abs(y+.5f-h*.5f)-(h*.5f-radius));
                float depth=radius-(float)Math.sqrt(dx*dx+dy*dy);
                // One physical pixel of coverage, not a dp-wide transparency ramp.
                float coverage=Math.min(1,Math.max(0,depth+.5f));
                pixels[y*w+x]=Math.round(255*coverage)<<24;
                float t=Math.min(1,Math.max(0,1-depth/edgeWidth));
                // Light grazes the upper/lower arcs; no uniform white outline.
                float normalY=dy/Math.max(1,radius-depth);
                float glint=normalY*normalY*t*t*t;
                shadow[y*w+x]=glint>.12f ? (Math.round(27*glint)<<24)|0x00fff9f3
                        : Math.round(12*t*t)<<24;
            }
            shade=Bitmap.createBitmap(shadow,w,h,Bitmap.Config.ARGB_8888);
            bitmap=Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888);
            return bitmap;
        }
    }
    // Keep API 31-only classes isolated from the legacy renderer.
    @android.annotation.TargetApi(31)
    private static final class GpuStrip {
        private final RenderNode node=new RenderNode("Gallery header backdrop");
        private Canvas recording;
        GpuStrip(float dp){
            node.setRenderEffect(RenderEffect.createBlurEffect(6*dp,6*dp,Shader.TileMode.CLAMP));
        }
        void begin(int w,int h){
            node.setPosition(0,0,w,h);
            recording=node.beginRecording(w,h);
            recording.drawColor(0xff000000);
        }
        void add(Bitmap image,RectF dest,Paint p){
            if(image==null)recording.drawRect(dest,p);
            else recording.drawBitmap(image,null,dest,p);
        }
        void finish(Canvas out){
            node.endRecording();recording=null;
            replay(out);
        }
        void replay(Canvas out){
            out.drawRenderNode(node);
        }
    }
    static final class Strip {
        final RectF rect=new RectF();
        Bitmap bitmap;
        Canvas canvas;
        int[] pixels,tmp;
        int end;
        void start(int w,int y,int stop,float step){
            end=stop;rect.set(0,y,w,stop);
            int cols=Math.max(1,Math.round(w/step)),rows=Math.max(1,Math.round((stop-y)/step));
            if(bitmap==null||bitmap.getWidth()!=cols||bitmap.getHeight()!=rows){
                bitmap=Bitmap.createBitmap(cols,rows,Bitmap.Config.ARGB_8888);
                canvas=new Canvas(bitmap);pixels=new int[cols*rows];tmp=new int[pixels.length];
            }
            bitmap.eraseColor(0xff000000);
            canvas.setMatrix(null);canvas.scale((float)cols/w,(float)rows/Math.max(1,stop-y));canvas.translate(0,-y);
        }
        void add(Bitmap image,RectF dest,Paint p){
            if(image==null)canvas.drawRect(dest,p);else canvas.drawBitmap(image,null,dest,p);
        }
        void blur(){
            int w=bitmap.getWidth(),h=bitmap.getHeight();
            bitmap.getPixels(pixels,0,w,0,0,w,h);
            for(int pass=0;pass<2;pass++){
                for(int y=0;y<h;y++)line(pixels,tmp,y*w,1,w);
                for(int x=0;x<w;x++)line(tmp,pixels,x,w,h);
            }
            bitmap.setPixels(pixels,0,w,0,0,w,h);
        }
        // Sliding 7-tap box filter with replicated borders. Input is opaque.
        static void line(int[] src,int[] dst,int start,int step,int count){
            int r=0,g=0,b=0;
            for(int j=-3;j<3;j++){
                int q=src[start+Math.max(0,Math.min(count-1,j))*step];
                r+=(q>>16)&255;g+=(q>>8)&255;b+=q&255;
            }
            for(int i=0;i<count;i++){
                int c=src[start+Math.min(count-1,i+3)*step];
                r+=(c>>16)&255;g+=(c>>8)&255;b+=c&255;
                dst[start+i*step]=0xff000000|(r/7<<16)|(g/7<<8)|b/7;
                c=src[start+Math.max(0,i-3)*step];r-=(c>>16)&255;g-=(c>>8)&255;b-=c&255;
            }
        }
    }
}
