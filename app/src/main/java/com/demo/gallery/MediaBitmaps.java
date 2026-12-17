package com.demo.gallery;
import android.content.Context;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import java.io.InputStream;

final class MediaBitmaps {
    static Bitmap read(Context ctx,PhotoInfo item,int edge,boolean square){
        try{
            Bitmap b=null;
            if(square&&Build.VERSION.SDK_INT>=29){
                try{b=ctx.getContentResolver().loadThumbnail(item.uri,new android.util.Size(edge,edge),null);}
                catch(Exception ignored){}
            }
            if(b==null&&item.video){
                MediaMetadataRetriever m=new MediaMetadataRetriever();
                try{m.setDataSource(ctx,item.uri);b=m.getFrameAtTime(-1);}finally{m.release();}
            }else if(b==null&&Build.VERSION.SDK_INT>=28){
                b=ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.getContentResolver(),item.uri),(d,i,src)->{
                    int w=i.getSize().getWidth(),h=i.getSize().getHeight();
                    float f=Math.min(1f,edge/(float)Math.max(w,h));
                    d.setTargetSize(Math.max(1,Math.round(w*f)),Math.max(1,Math.round(h*f)));
                    d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
            }else if(b==null){
                BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                try(InputStream in=ctx.getContentResolver().openInputStream(item.uri)){BitmapFactory.decodeStream(in,null,o);}
                o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>edge*1.5)o.inSampleSize*=2;
                o.inJustDecodeBounds=false;
                try(InputStream in=ctx.getContentResolver().openInputStream(item.uri)){b=BitmapFactory.decodeStream(in,null,o);}
            }
            if(b==null)return null;
            if(Build.VERSION.SDK_INT>=26&&b.getConfig()==Bitmap.Config.HARDWARE)b=b.copy(Bitmap.Config.ARGB_8888,false);
            if(!square)return b;
            int w=b.getWidth(),h=b.getHeight(),s=Math.min(w,h);
            Bitmap crop=Bitmap.createBitmap(b,(w-s)/2,(h-s)/2,s,s);
            return Bitmap.createScaledBitmap(crop,edge,edge,true);
        }catch(Exception bad){return null;}
    }
    static String localPlace(Context ctx,PhotoInfo p){
        if(p.video)return "";
        try(InputStream in=ctx.getContentResolver().openInputStream(p.uri)){
            android.media.ExifInterface ex=new android.media.ExifInterface(in);
            String area=ex.getAttribute(android.media.ExifInterface.TAG_GPS_AREA_INFORMATION);
            if(area!=null&&!area.trim().isEmpty()&&area.length()<48)return area.trim();
            float[] ll=new float[2];if(ex.getLatLong(ll)&&(ll[0]!=0||ll[1]!=0))return String.format(java.util.Locale.US,"%.4f°, %.4f°",ll[0],ll[1]);
        }catch(Exception ignored){}return "";
    }
}
