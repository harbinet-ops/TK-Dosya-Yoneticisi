package com.tk.dosyoneticisi;

import java.util.*;

/** Local exemplar-based repair: copy real image patches, never average away their texture. */
public final class TextureInpaint {
    private TextureInpaint() {}
    public static int[] repair(int[] pixels,boolean[] mask,int w,int h) {
        int n=Math.multiplyExact(w,h);
        if(pixels.length!=n||mask.length!=n)throw new IllegalArgumentException("Geçersiz resim");
        int count=0;
        for(boolean m:mask)if(m)count++;
        if(count==0)throw new IllegalArgumentException("Önce kaldırılacak nesneyi boyayın");
        if(count>=n*.45)throw new IllegalArgumentException("Daha küçük bir alan seçin; geniş alanlarda doku kaynağı yetersiz kalır.");
        int[] out=pixels.clone(), integral=new int[(w+1)*(h+1)], origin=new int[n];
        boolean[] missing=mask.clone(), queued=new boolean[n];
        Arrays.fill(origin,-1);
        int pitch=w+1;
        for(int y=0;y<h;y++){
            int row=0;
            for(int x=0;x<w;x++){
                if(mask[y*w+x])row++;
                integral[(y+1)*pitch+x+1]=integral[y*pitch+x+1]+row;
            }
        }
        int radius=Math.max(2,Math.min(12,Math.min(w,h)/120+2));
        int[] queue=new int[count];
        int head=0,tail=0;
        for(int i=0;i<n;i++)if(mask[i]&&edge(missing,i,w,h)){queue[tail++]=i;queued[i]=true;}
        Random random=new Random(20481L);
        while(head<tail){
            int i=queue[head++];
            if(!missing[i])continue;
            if(Thread.currentThread().isInterrupted())throw new IllegalStateException("İşlem iptal edildi");
            int x=i%w,y=i/w;
            int l=Math.max(-radius,-x),r=Math.min(radius,w-1-x),t=Math.max(-radius,-y),b=Math.min(radius,h-1-y);
            // Find matching real, unmasked patches. The source never contains the removed object.
            Match best=new Match();
            int step=Math.max(1,radius/3);
            for(int dy=t;dy<=b;dy+=step)for(int dx=l;dx<=r;dx+=step){
                int p=(y+dy)*w+x+dx;
                if(origin[p]>=0)tryPatch(best,origin[p]%w-dx,origin[p]/w-dy,x,y,l,r,t,b,step,w,h,integral,out,pixels,missing,mask);
            }
            // Strong local continuity candidates and a deterministic multiscale search.
            int range=Math.max(radius*4,Math.min(Math.max(w,h),radius*24));
            for(int distance=2*radius;distance<=range;distance+=Math.max(2,radius*2)){
                for(int dy=-1;dy<=1;dy++)for(int dx=-1;dx<=1;dx++)if(dx!=0||dy!=0)
                    tryPatch(best,x+dx*distance,y+dy*distance,x,y,l,r,t,b,step,w,h,integral,out,pixels,missing,mask);
            }
            for(int j=0;j<72;j++){
                int cx,cy;
                if(j<48){cx=x+random.nextInt(2*range+1)-range;cy=y+random.nextInt(2*range+1)-range;}
                else{cx=random.nextInt(w);cy=random.nextInt(h);}
                tryPatch(best,cx,cy,x,y,l,r,t,b,step,w,h,integral,out,pixels,missing,mask);
            }
            if(best.x<0){
                // Exhaustively look for an unmarked patch if the local random search was unlucky.
                for(int cy=-t;cy<h-b&&best.x<0;cy+=Math.max(1,radius))
                    for(int cx=-l;cx<w-r&&best.x<0;cx+=Math.max(1,radius))
                        tryPatch(best,cx,cy,x,y,l,r,t,b,step,w,h,integral,out,pixels,missing,mask);
            }
            if(best.x<0)throw new IllegalArgumentException("Uygun arka plan dokusu bulunamadı. Daha küçük parçaları ayrı ayrı silin.");
            for(int dy=t;dy<=b;dy++)for(int dx=l;dx<=r;dx++){
                int p=(y+dy)*w+x+dx;
                if(!missing[p])continue;
                int q=(best.y+dy)*w+best.x+dx;
                out[p]=pixels[q];origin[p]=q;missing[p]=false;
            }
            // Only the immediate outside perimeter can become a new fill front.
            for(int dy=t-1;dy<=b+1;dy++)for(int dx=l-1;dx<=r+1;dx++){
                if(dx>=l&&dx<=r&&dy>=t&&dy<=b)continue;
                if(x+dx<0||x+dx>=w||y+dy<0||y+dy>=h)continue;
                int p=(y+dy)*w+x+dx;
                if(missing[p]&&!queued[p]&&edge(missing,p,w,h)){queued[p]=true;queue[tail++]=p;}
            }
        }
        for(boolean m:missing)if(m)throw new IllegalArgumentException("Seçilen alan onarılamadı");
        return out;
    }
    private static boolean edge(boolean[] m,int i,int w,int h){
        int x=i%w,y=i/w;
        return (x>0&&!m[i-1])||(x<w-1&&!m[i+1])||(y>0&&!m[i-w])||(y<h-1&&!m[i+w]);
    }
    private static final class Match {int x=-1,y=-1; double score=Double.POSITIVE_INFINITY;}
    private static void tryPatch(Match best,int cx,int cy,int x,int y,int l,int r,int t,int b,int step,int w,int h,int[] integral,int[] out,int[] source,boolean[] missing,boolean[] mask){
        if(cx+l<0||cy+t<0||cx+r>=w||cy+b>=h)return;
        int pitch=w+1, x0=cx+l,x1=cx+r+1,y0=cy+t,y1=cy+b+1;
        int covered=integral[y1*pitch+x1]-integral[y0*pitch+x1]-integral[y1*pitch+x0]+integral[y0*pitch+x0];
        if(covered!=0)return;
        long sum=0;int weight=0;
        for(int dy=t;dy<=b;dy+=step)for(int dx=l;dx<=r;dx+=step){
            int p=(y+dy)*w+x+dx;
            if(missing[p])continue;
            int a=out[p],c=source[(cy+dy)*w+cx+dx];
            int dr=((a>>16)&255)-((c>>16)&255),dg=((a>>8)&255)-((c>>8)&255),db=(a&255)-(c&255);
            int k=mask[p]?1:3;
            sum+=(long)k*(dr*dr+dg*dg+db*db);weight+=k;
        }
        if(weight==0)return;
        double distance=Math.hypot(cx-x,cy-y);
        // Slight locality preference, but matching texture and edges dominate.
        double score=(double)sum/weight+distance*.65;
        if(score<best.score){best.score=score;best.x=cx;best.y=cy;}
    }
}
