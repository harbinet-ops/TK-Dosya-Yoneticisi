package com.tk.dosyoneticisi;

import java.util.Arrays;

/** Pure pixel-mask operations, shared by the on-device models and editor. */
public final class SelectionMask {
    private SelectionMask() {}
    public static int count(boolean[] mask) {int count=0;for(boolean b:mask)if(b)count++;return count;}
    public static boolean[] merge(boolean[] previous,boolean[] stroke,boolean erase){
        if(previous!=null&&previous.length!=stroke.length)throw new IllegalArgumentException("Mask dimensions differ");
        boolean[] result=previous==null?new boolean[stroke.length]:previous.clone();
        for(int i=0;i<result.length;i++)if(stroke[i])result[i]=!erase;
        return result;
    }
    public static int[] bounds(boolean[] m,int w,int h){
        check(m,w,h);
        int l=w,t=h,r=0,b=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)if(m[y*w+x]){
            l=Math.min(l,x);t=Math.min(t,y);r=Math.max(r,x+1);b=Math.max(b,y+1);
        }
        return r>l&&b>t?new int[]{l,t,r,b}:null;
    }
    /** Linear-time square dilation to cover object edges instead of leaving a ghost outline. */
    public static boolean[] dilate(boolean[] m,int w,int h,int radius){
        check(m,w,h);
        if(radius<=0)return m.clone();
        int r=Math.min(radius,Math.max(w,h));
        boolean[] horizontal=new boolean[m.length],out=new boolean[m.length];
        for(int y=0;y<h;y++){
            int base=y*w,n=0;
            for(int x=0;x<Math.min(w,r+1);x++)if(m[base+x])n++;
            for(int x=0;x<w;x++){
                horizontal[base+x]=n>0;
                if(x-r>=0&&m[base+x-r])n--;
                if(x+r+1<w&&m[base+x+r+1])n++;
            }
        }
        for(int x=0;x<w;x++){
            int n=0;
            for(int y=0;y<Math.min(h,r+1);y++)if(horizontal[y*w+x])n++;
            for(int y=0;y<h;y++){
                out[y*w+x]=n>0;
                if(y-r>=0&&horizontal[(y-r)*w+x])n--;
                if(y+r+1<h&&horizontal[(y+r+1)*w+x])n++;
            }
        }
        return out;
    }
    /** Keep only the connected component at the user's prompt; do not select unrelated objects. */
    public static boolean[] component(boolean[] m,int w,int h,int px,int py,int tolerance){
        check(m,w,h);
        if(px<0||py<0||px>=w||py>=h)throw new IllegalArgumentException("Invalid point");
        int seed=py*w+px;
        if(!m[seed]){
            int best=-1,distance=Integer.MAX_VALUE;
            for(int y=Math.max(0,py-tolerance);y<=Math.min(h-1,py+tolerance);y++)
                for(int x=Math.max(0,px-tolerance);x<=Math.min(w-1,px+tolerance);x++){
                    int d=(x-px)*(x-px)+(y-py)*(y-py);
                    if(m[y*w+x]&&d<distance&&d<=tolerance*tolerance){best=y*w+x;distance=d;}
                }
            if(best<0)return new boolean[m.length];
            seed=best;
        }
        boolean[] result=new boolean[m.length];
        int[] queue=new int[m.length];int head=0,tail=0;
        queue[tail++]=seed;result[seed]=true;
        while(head<tail){
            int i=queue[head++],x=i%w,y=i/w;
            for(int yy=Math.max(0,y-1);yy<=Math.min(h-1,y+1);yy++)
                for(int xx=Math.max(0,x-1);xx<=Math.min(w-1,x+1);xx++){
                    int j=yy*w+xx;
                    if(m[j]&&!result[j]){result[j]=true;queue[tail++]=j;}
                }
        }
        return result;
    }
    /** Nearest-neighbour mapping keeps the binary model's selection binary. */
    public static boolean[] resize(boolean[] m,int fromW,int fromH,int w,int h){
        check(m,fromW,fromH);
        if(w<=0||h<=0)throw new IllegalArgumentException("Invalid dimensions");
        boolean[] result=new boolean[Math.multiplyExact(w,h)];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)
            result[y*w+x]=m[Math.min(fromH-1,(int)(((y+.5)*fromH)/h))*fromW+Math.min(fromW-1,(int)(((x+.5)*fromW)/w))];
        return result;
    }
    private static void check(boolean[] m,int w,int h){if(w<=0||h<=0||m.length!=Math.multiplyExact(w,h))throw new IllegalArgumentException("Invalid dimensions");}
}
