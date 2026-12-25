import com.tk.dosyoneticisi.TextureInpaint;
import java.util.*;
class TextureInpaintTest {
    public static void main(String[] args){
        int w=120,h=84;
        int[] base=new int[w*h], damaged;
        boolean[] mask=new boolean[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)base[y*w+x]=((x/3+y/3)%2==0)?0xff202830:0xffe1d7c9;
        damaged=base.clone();
        for(int y=22;y<56;y++)for(int x=44;x<76;x++){mask[y*w+x]=true;damaged[y*w+x]=0xffcc0000;}
        int[] result=TextureInpaint.repair(damaged,mask,w,h);
        Set<Integer> colors=new HashSet<>();int exact=0,total=0;
        for(int i=0;i<result.length;i++){
            if(mask[i]){colors.add(result[i]);total++;if(result[i]==base[i])exact++;}
            else if(result[i]!=base[i])throw new AssertionError("Unmasked pixels changed");
        }
        if(colors.size()!=2||colors.contains(0xffcc0000)||exact<total*0.65)throw new AssertionError("Texture structure not preserved: "+exact+"/"+total);
        System.out.println("PASS: exemplar repair preserved outside pixels and real checker texture ("+exact+"/"+total+" matched).");
    }
}
