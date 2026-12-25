import com.tk.dosyoneticisi.SelectionMask;
import java.util.Arrays;
class SelectionMaskTest{
  static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
  public static void main(String[] args){
    boolean[] a=new boolean[49];a[3*7+3]=true;a[0]=true;
    boolean[] connected=SelectionMask.component(a,7,7,3,3,0);
    check(SelectionMask.count(connected)==1&&connected[24],"select only tapped component");
    boolean[] bigger=SelectionMask.dilate(connected,7,7,1);
    check(SelectionMask.count(bigger)==9&&bigger[16]&&bigger[32],"dilate object edges");
    check(Arrays.equals(SelectionMask.bounds(bigger,7,7),new int[]{2,2,5,5}),"mask bounds");
    check(SelectionMask.count(SelectionMask.merge(bigger,connected,true))==8,"subtract stroke");
    check(SelectionMask.count(SelectionMask.merge(connected,a,false))==2,"union auto selections");
    check(SelectionMask.count(SelectionMask.resize(connected,7,7,14,14))==4,"mask scale");
    check(SelectionMask.count(SelectionMask.component(a,7,7,3,2,1))==1,"near prompt");
    check(SelectionMask.count(SelectionMask.dilate(a,7,7,0))==2,"zero margin");
    System.out.println("PASS: AI selection connected component, union, eraser, edge expansion, bounds and scaling.");
  }
}
