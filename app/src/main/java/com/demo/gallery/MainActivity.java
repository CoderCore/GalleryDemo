package com.demo.gallery;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private TimelineCanvasView timeline;
    private TextView subtitle;
    private List<PhotoInfo> photos = new ArrayList<>();
    private final SimpleDateFormat dayFmt = new SimpleDateFormat("yyyy年M月d日", Locale.US);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(),false);
        if(android.os.Build.VERSION.SDK_INT>=29){
            getWindow().setNavigationBarContrastEnforced(false);
            getWindow().setStatusBarContrastEnforced(false);
        }
        setContentView(R.layout.activity_main);

        subtitle = findViewById(R.id.subtitle);
        timeline = (TimelineCanvasView) findViewById(R.id.timeline);
        View root=findViewById(R.id.gallery_root), header=findViewById(R.id.toolbar);
        android.view.ViewGroup nav=findViewById(R.id.bottom_nav);
        timeline.setBars(header,nav);
        float dp=getResources().getDisplayMetrics().density;
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{
            androidx.core.graphics.Insets safe=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()
                    |androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            int side=Math.round(15.5f*dp);
            header.setPadding(side+safe.left,safe.top+Math.round(dp),side+safe.right,0);
            android.widget.FrameLayout.LayoutParams lp=(android.widget.FrameLayout.LayoutParams)nav.getLayoutParams();
            lp.setMargins(side+safe.left,0,side+safe.right,Math.max(safe.bottom,Math.round(15.5f*dp)));
            nav.setLayoutParams(lp);
            return insets;
        });
        timeline.setRangeListener((first, last) -> updateSubtitle(first, last));
        timeline.setTapListener((idx,p)->openViewer(idx));

        // ⊞ 按钮 = 沿 flag 轴 {3,5,15,31} 步进下一档
        ImageButton btnCols = findViewById(R.id.btn_columns);
        btnCols.setOnClickListener(v -> timeline.stepFlag());

        ensurePermission();
    }

    private static final int REQ_MEDIA = 42;

    private MediaViewer viewer;
    private void openViewer(int index){
        if(viewer!=null)return;
        android.widget.FrameLayout root=findViewById(R.id.gallery_root);
        viewer=new MediaViewer(this,photos,index,selected->{
            timeline.revealItem(selected);
            root.removeView(viewer);viewer=null;
        });
        root.addView(viewer,new android.widget.FrameLayout.LayoutParams(-1,-1));
        if(android.os.Build.VERSION.SDK_INT>=33)BackBridge.attach(viewer);
    }
    @android.annotation.TargetApi(33)
    private static class BackBridge {
        static void attach(MediaViewer v){
            android.window.OnBackInvokedDispatcher d=v.findOnBackInvokedDispatcher();if(d==null)return;
            android.window.OnBackInvokedCallback back=v::close;
            d.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,back);
            v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                public void onViewAttachedToWindow(View view){}
                public void onViewDetachedFromWindow(View view){d.unregisterOnBackInvokedCallback(back);}
            });
        }
    }
    @Override public void onBackPressed(){if(viewer!=null)viewer.close();else super.onBackPressed();}
    @Override protected void onPause(){if(viewer!=null)viewer.pause();super.onPause();}
    private void ensurePermission(){
        int api=android.os.Build.VERSION.SDK_INT;
        String[] perms=api>=34?new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED}:
            api>=33?new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO}:new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
        boolean full=true;
        for(int i=0;i<Math.min(2,perms.length);i++)full&=checkSelfPermission(perms[i])==PackageManager.PERMISSION_GRANTED;
        if(full||(api>=34&&checkSelfPermission(perms[2])==PackageManager.PERMISSION_GRANTED))loadPhotos();
        else requestPermissions(perms,REQ_MEDIA);
    }
    @Override public void onRequestPermissionsResult(int code,String[] perms,int[] results){
        super.onRequestPermissionsResult(code,perms,results);if(code==REQ_MEDIA)loadPhotos();
    }

    // ---------- 顶部日期范围副标题（参照系统相册"2026年12月7日至12日"） ----------

    private void updateSubtitle(int first, int last) {
        if (photos.isEmpty() || first < 0 || last < first) return;
        if (last >= photos.size()) last = photos.size() - 1;
        if (first >= photos.size()) first = photos.size() - 1;
        long start = photos.get(first).dateTaken;
        long end = photos.get(last).dateTaken;
        String label=formatRange(start,end);
        if(!label.contentEquals(subtitle.getText())) subtitle.setText(label);
    }

    private String formatRange(long startMs, long endMs) {
        java.util.Calendar s = java.util.Calendar.getInstance();
        s.setTimeInMillis(startMs);
        java.util.Calendar e = java.util.Calendar.getInstance();
        e.setTimeInMillis(endMs);
        int sy = s.get(java.util.Calendar.YEAR), sm = s.get(java.util.Calendar.MONTH), sd = s.get(java.util.Calendar.DAY_OF_MONTH);
        int ey = e.get(java.util.Calendar.YEAR), em = e.get(java.util.Calendar.MONTH), ed = e.get(java.util.Calendar.DAY_OF_MONTH);
        if (sy == ey && sm == em && sd == ed) {
            return sy + "年" + (sm + 1) + "月" + sd + "日";
        }
        String head = sy + "年" + (sm + 1) + "月" + sd + "日";
        if (sy == ey && sm == em) return head + "至" + ed + "日";
        if (sy == ey) return head + "至" + (em + 1) + "月" + ed + "日";
        return head + "至" + ey + "年" + (em + 1) + "月" + ed + "日";
    }

    // ---------- 数据 ----------

    private void loadPhotos() {
        new Thread(() -> {
            List<PhotoInfo> list = queryPhotos();
            runOnUiThread(() -> {
                if(isDestroyed()||isFinishing())return;
                if(list.isEmpty())subtitle.setText("暂无可访问的照片或视频");
                photos.clear();
                photos.addAll(list);
                timeline.setPhotos(photos);
            });
        }).start();
    }

    private List<PhotoInfo> queryPhotos() {
        List<PhotoInfo> out = new ArrayList<>();
        for(boolean video:new boolean[]{false,true}){
            Uri collection=video?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            String[] projection=video?new String[]{"_id","datetaken","width","height","date_added","date_modified","_size","duration"}:
                    new String[]{"_id","datetaken","width","height","date_added","date_modified","_size"};
            if(android.os.Build.VERSION.SDK_INT>=30){projection=java.util.Arrays.copyOf(projection,projection.length+1);projection[projection.length-1]="generation_modified";}
            try(Cursor c=getContentResolver().query(collection,projection,null,null,"_id ASC")){
                while(c!=null&&c.moveToNext()){
                    long time=c.getLong(1);if(time<=0)time=c.getLong(4)*1000L;
                    out.add(new PhotoInfo(ContentUris.withAppendedId(collection,c.getLong(0)),c.getInt(2),c.getInt(3),time,video,video?c.getLong(7):0,c.getLong(5),c.getLong(6),android.os.Build.VERSION.SDK_INT>=30?c.getLong(projection.length-1):0));
                }
            }catch(SecurityException denied){/* Only the authorized collection contributes. */}
        }
        out.sort(java.util.Comparator.comparingLong(p->p.dateTaken));
        return out;
    }
}
