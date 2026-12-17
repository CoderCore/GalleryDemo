package com.demo.gallery;
import android.content.Context;
import android.graphics.*;
import android.util.Log;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

final class JpegThumbs {
    private static volatile JpegThumbs shared;
    static synchronized JpegThumbs get(Context ctx){if(shared==null)shared=new JpegThumbs(ctx.getApplicationContext());return shared;}
    final Context ctx;
    final ThumbDisk disk;
    final AtomicInteger hits=new AtomicInteger(),misses=new AtomicInteger(),writes=new AtomicInteger();
    // Bounded backlog. On saturation the decoder writes synchronously, never the UI.
    final ThreadPoolExecutor writer=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4),new ThreadPoolExecutor.CallerRunsPolicy());
    private JpegThumbs(Context ctx){this.ctx=ctx;disk=new ThumbDisk(ctx.getCacheDir());writer.allowCoreThreadTimeOut(true);}
    private Bitmap cached(String id,int edge){
        File file=disk.find(id,edge);if(file==null)return null;
        BitmapFactory.Options opt=new BitmapFactory.Options();opt.inPreferredConfig=Bitmap.Config.RGB_565;
        Bitmap b=BitmapFactory.decodeFile(file.getPath(),opt);
        if(b==null||b.getWidth()!=edge||b.getHeight()!=edge){disk.invalid(file);return null;}
        hits.incrementAndGet();return convert(b,edge);
    }
    private static Bitmap convert(Bitmap b,int edge){
        if(b.getConfig()==Bitmap.Config.RGB_565&&b.getWidth()==edge&&b.getHeight()==edge)return b;
        Bitmap s=Bitmap.createBitmap(edge,edge,Bitmap.Config.RGB_565);
        new Canvas(s).drawBitmap(b,null,new Rect(0,0,edge,edge),new Paint(Paint.DITHER_FLAG|Paint.FILTER_BITMAP_FLAG));return s;
    }
    private void persist(String id,int edge,Bitmap src){
        writer.execute(()->{
            try{if(disk.put(id,edge,out->src.compress(Bitmap.CompressFormat.JPEG,edge==64?82:90,out)))writes.incrementAndGet();}
            catch(IOException|RuntimeException ex){Log.w("GalleryThumb","JPEG cache unavailable");}
        });
    }
    Bitmap read(PhotoInfo item,int edge){
        String id=item.cacheId;Bitmap hit=cached(id,edge);if(hit!=null)return hit;
        misses.incrementAndGet();Bitmap src=edge==64?cached(id,384):null;
        if(src==null)src=MediaBitmaps.read(ctx,item,edge,true);
        if(src==null)return null;
        // Never compress an Ultra HDR source directly or use these SDR tiles for the full viewer.
        Bitmap result=convert(src,edge);persist(id,edge,result);
        if(edge==384&&disk.find(id,64)==null)persist(id,64,convert(src,64));
        return result;
    }
}
