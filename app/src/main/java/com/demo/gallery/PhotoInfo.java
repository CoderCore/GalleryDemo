package com.demo.gallery;

import android.net.Uri;

/** 一张照片的元数据 + 占位颜色种子 */
public final class PhotoInfo {
    public final Uri uri;
    public final int width;
    public final int height;
    public final long dateTaken; // epoch ms
    public final int seedColor;

    final String cacheId;
    final boolean video;
    final String duration;
    public PhotoInfo(Uri uri, int width, int height, long dateTaken,boolean video,long ms,long modified,long bytes,long generation) {
        cacheId=ThumbDisk.key(uri.toString(),modified,bytes,generation);
        this.video=video;
        long sec=Math.max(0,ms/1000);
        duration=!video?null:sec>=3600?String.format(java.util.Locale.US,"%d:%02d:%02d",sec/3600,sec/60%60,sec%60):String.format(java.util.Locale.US,"%02d:%02d",sec/60,sec%60);
        this.uri = uri;
        this.width = width;
        this.height = height;
        this.dateTaken = dateTaken;
        seedColor = placeholder(uri.hashCode());
    }

    static int placeholder(int h) {
        int[] palette = {0xFFD6D3CE, 0xFFCBD2C4, 0xFFD8CFBF, 0xFFCFC7D8,
                0xFFBFCFD8, 0xFFD8CFCF, 0xFFCFD8C6, 0xFFD2CFD8};
        return palette[Math.abs(h) % palette.length];
    }
}
