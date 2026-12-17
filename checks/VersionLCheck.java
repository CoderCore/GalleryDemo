package com.demo.gallery;
public class VersionLCheck {
 static int checks;
 static void test(boolean ok){if(!ok)throw new AssertionError("failed: "+checks);checks++;}
 public static void main(String[] args){
  ZoomGrid g=new ZoomGrid();g.gap=3;g.inset=392;g.footer=301;
  for(int n:new int[]{1,2,3,4,5,6,29,31,32,1001,2752,5000})for(int c:ZoomGrid.FLAGS){
   int pad=ZoomGrid.pad(n,c);test(ZoomGrid.col(n-1,n,c)==c-1);
   g.update(c,1216,2370,n,0,0,10000,0,0,1);test(g.y==392);test(g.index(-1,0,c,n)==-1);
   for(int i=0;i<n;i++){
    int x=ZoomGrid.col(i,n,c),y=ZoomGrid.row(i,n,c);
    test(g.index(x-pad,y,c,n)==i);test(y*c+x-pad==i);
   }
   g.update(c,1216,2370,n,n-1,0,-10000000,0,0,1);
   if(((n+c-1)/c)*g.pitch+690>=2370)test(Math.abs(g.y+g.pitch-3+301-2370)<.2);
   else test(Math.abs(g.y-392-ZoomGrid.row(n-1,n,c)*g.pitch)<.1);
  }
  for(int w:new int[]{300,1216,2640})for(int h:new int[]{300,1216,2640})for(int iw:new int[]{1080,4000,9000})for(int ih:new int[]{300,1920,4000}){
   float fit=ViewerMath.fit(w,h,iw,ih),z=ViewerMath.fill(w,h,iw,ih);
   test(iw*fit<=w+.01&&ih*fit<=h+.01);test(iw*fit*z>=w-.01&&ih*fit*z>=h-.01);test(z>=1);test(ViewerMath.bound(100,200,400)==0);
  }
  test(ViewerMath.step(-450,1000,0,2,5)==1);test(ViewerMath.step(450,1000,0,2,5)==-1);test(ViewerMath.step(-450,1000,0,4,5)==0);test(ViewerMath.step(450,1000,0,0,5)==0);test(ViewerMath.step(10,1000,10,2,5)==0);
  System.out.println(checks+" assertions passed");
 }
}
