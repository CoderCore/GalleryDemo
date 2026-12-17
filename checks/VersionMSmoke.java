package com.demo.gallery;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.io.*;
import javax.imageio.ImageIO;
import java.util.*;
public class VersionMSmoke {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  File cache=new File(args[0]);ThumbDisk d=new ThumbDisk(cache);
  String key=ThumbDisk.key("test",1,10,20);ok(!key.equals(ThumbDisk.key("test",1,10,21)));
  for(int edge:new int[]{64,384}){
   if(args[1].equals("cold")){
    ok(d.find(key,edge)==null);BufferedImage img=new BufferedImage(edge,edge,BufferedImage.TYPE_USHORT_565_RGB);
    for(int i=0;i<edge;i++)for(int j=0;j<edge;j++)img.setRGB(i,j,(i*17<<8)^j*313);
    ok(d.put(key,edge,os->ImageIO.write(img,"jpg",os)));
   }
   File f=d.find(key,edge);ok(f!=null);BufferedImage b=ImageIO.read(f);ok(b.getWidth()==edge&&b.getHeight()==edge);
   ok(d.put(key,edge,os->{throw new AssertionError("unexpected rewrite");}));
   System.out.println(args[1]+" JPEG "+edge+" bytes="+f.length());
  }
  if(!args[1].equals("cold"))return;
  String bad=ThumbDisk.key("bad",0,0,0);ok(!d.put(bad,64,o->{o.write(2);return false;}));ok(d.find(bad,64)==null);
  ThumbDisk small=new ThumbDisk(new File(cache,"evict"),300,200);
  for(int k=0;k<4;k++){
    String id=ThumbDisk.key("x",k,0,0);ok(small.put(id,64,o->{o.write(new byte[100]);return true;}));small.file(id,64).setLastModified(1000L+k*1000);
  }
  ok(!small.file(ThumbDisk.key("x",0,0,0),64).exists());ok(small.file(ThumbDisk.key("x",3,0,0),64).exists());
  VisibleThumbs<Integer,Integer> mem=new VisibleThumbs<>(n->n*n*2);
  for(int c:new int[]{3,5,15,31,5,3}){
   int n=c*((int)Math.ceil(2640*c/1219.0)+1),edge=VisibleThumbs.tier(c),peak=0;
   for(int frame=0;frame<150;frame++){
    int start=Math.min(frame,30)*c;mem.begin();int miss=0;
    for(int i=start;i<start+n;i++){
     Integer got=mem.visit(i);if(got==null||got!=edge){miss++;mem.put(i,edge);}
    }
    mem.end();if(frame>30)ok(miss==0);ok(mem.current.size()==n&&mem.old<=6<<20);peak=Math.max(peak,mem.pinned+mem.old);ok(peak<=32<<20);
   }
   System.out.printf("cols=%d n=%d peak=%.2f MiB stable misses=0%n",c,n,peak/1048576.0);
  }
  System.out.println("cold suite OK: invalidation, partial write, eviction and visible ownership");
 }
}
