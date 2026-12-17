package com.demo.gallery;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Only disposable SDR derivatives live here. Never write to a media URI. */
final class ThumbDisk {
    interface Encoder {boolean write(OutputStream out)throws IOException;}
    final File root;
    final long limit,target;
    private long bytes=-1;
    ThumbDisk(File cache){this(cache,512L<<20,400L<<20);}
    ThumbDisk(File cache,long limit,long target){
        this.limit=limit;this.target=target;root=new File(cache,"thumbnails/jpeg-sdr-v1");
    }
    static String key(String media,long modified,long size,long generation){
        try{
            byte[] hash=MessageDigest.getInstance("SHA-256").digest((media+":"+modified+":"+size+":"+generation).getBytes(StandardCharsets.UTF_8));
            StringBuilder b=new StringBuilder(64);for(byte v:hash)b.append(Integer.toHexString((v&255)+256),1,3);return b.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    File file(String key,int edge){
        if(edge!=64&&edge!=384)throw new IllegalArgumentException();
        return new File(root,edge+"/"+key.substring(0,2)+"/"+key+".jpg");
    }
    File find(String key,int edge){
        File f=file(key,edge);if(!f.isFile())return null;
        long now=System.currentTimeMillis();if(now-f.lastModified()>60000)f.setLastModified(now);return f;
    }
    synchronized void invalid(File f){if(f.delete())bytes=-1;}
    synchronized boolean put(String key,int edge,Encoder enc)throws IOException{
        File f=file(key,edge);if(f.isFile())return true;
        File dir=f.getParentFile();if(!dir.isDirectory()&&!dir.mkdirs()&&!dir.isDirectory())return false;
        if(dir.getUsableSpace()<(96L<<20))return false;
        if(bytes<0)scan();
        File tmp=File.createTempFile("new-",".part",dir);
        try{
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){if(!enc.write(out))return false;}
            if(tmp.length()==0||tmp.length()>limit)return false;
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE);
            bytes+=f.length();if(bytes>limit)scan();return f.isFile();
        }finally{tmp.delete();}
    }
    private static File[] children(File d){File[] fs=d.listFiles();return fs==null?new File[0]:fs;}
    private void scan(){
        bytes=0;ArrayList<File> files=new ArrayList<>();
        for(int size:new int[]{64,384})for(File dir:children(new File(root,""+size)))for(File f:children(dir)){
            if(f.getName().endsWith(".jpg")){files.add(f);bytes+=f.length();}
            else if(f.getName().endsWith(".part")&&System.currentTimeMillis()-f.lastModified()>86400000)f.delete();
        }
        if(bytes<=limit)return;
        Map<File,Long> times=new HashMap<>();for(File f:files)times.put(f,f.lastModified());
        files.sort(Comparator.comparingLong(times::get));
        for(File f:files){if(bytes<=target)break;long n=f.length();if(f.delete())bytes-=n;}
    }
}
