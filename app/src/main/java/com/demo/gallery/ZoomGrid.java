package com.demo.gallery;

/** Both layouts share a single lattice, indexed relative to the pinned photo. */
final class ZoomGrid {
    static final int[] FLAGS = {3,5,15,31};
    int a,b,id;
    int gap=1,inset,footer,count;
    static int pad(int n,int cols){return (cols-n%cols)%cols;}
    static int row(int i,int n,int cols){return (i+pad(n,cols))/cols;}
    static int col(int i,int n,int cols){return (i+pad(n,cols))%cols;}
    float pitch,x,y,t,scale;
    static int nearest(float c) {
        int i=0;
        while(i+1<FLAGS.length && c>Math.sqrt(FLAGS[i]*FLAGS[i+1])) i++;
        return i;
    }
    static float mix(float a,float b,float t){return t==1?b:a+(b-a)*t;}
    static float bounded(float v,float hi){return Math.max(0,Math.min(v,hi));}
    void update(float c,int width,int height,int count,int anchor,float fx,float fy,float u,float v,float release){
        id=anchor;this.count=count;
        int i=0;
        while(i+1<FLAGS.length && c>FLAGS[i+1]) i++;
        a=FLAGS[i]; b=FLAGS[Math.min(i+1,FLAGS.length-1)];
        float density=Math.max(3,Math.min(31,c));
        t=a==b?0:(density-a)/(b-a);
        if(t==1){a=b;t=0;} else if(t==0)b=a;
        scale=1+0.12f*(float)Math.tanh(Math.log(density/c)*3);
        pitch=(width+(float)gap)/density*scale;
        x=mix(fx-u*pitch,mix(col(id,count,a),col(id,count,b),t)*pitch,release);
        float free=fy-v*pitch;
        y=mix(free,mix(limit(a,count,height,free),limit(b,count,height,free),t),release);
    }
    private float limit(int cols,int count,int h,float free){
        float top=inset+row(id,count,cols)*pitch;
        float max=((count+cols-1)/cols)*pitch-gap-h+inset+footer;
        return top-bounded(top-free,max);
    }
    int index(int dx,int dy,int cols,int count){
        int col=col(id,count,cols)+dx;
        int k=id+dx+dy*cols;
        return col<0||col>=cols||k<0||k>=count?-1:k;
    }
}
