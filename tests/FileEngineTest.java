import com.tk.dosyoneticisi.FileEngine;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

class FileEngineTest {
    interface Checked { void run() throws Exception; }
    static void check(boolean b,String message) { if(!b) throw new AssertionError(message); }
    static void denied(Checked c) throws Exception {
        try { c.run(); } catch(IOException expected) { return; }
        throw new AssertionError("Expected refusal");
    }
    public static void main(String[] args) throws Exception {
        File root=Files.createTempDirectory("tk-files-test").toFile().getCanonicalFile();
        try {
            FileEngine e=new FileEngine(root);
            File images=e.mkdir(root,"TK Resim");
            File file=new File(images,"Foto.jpg"); Files.write(file.toPath(),new byte[]{1,2,3});
            File hidden=e.mkdir(root,".gizli"); Files.write(new File(hidden,"gelen.APK").toPath(),new byte[]{7});
            check(e.search(".apk",true,100,f->{}).size()==1,"case insensitive extension");
            check(e.search(".apk",false,100,f->{}).isEmpty(),"hidden filter");
            File archive=e.zip(List.of(images),root,"TK Resim.zip");
            check(archive.isFile()&&file.exists(),"ZIP keeps original");
            File extracted=e.unzip(archive,root,"Açılan");
            check(Arrays.equals(Files.readAllBytes(new File(extracted,"TK Resim/Foto.jpg").toPath()),new byte[]{1,2,3}),"ZIP roundtrip");
            File custom=e.mkdir(root,"Özel hedef");
            FileEngine.Extraction direct=e.unzipTo(archive,e,custom,null,FileEngine.Conflict.RENAME);
            check(direct.extracted==1&&new File(custom,"TK Resim/Foto.jpg").isFile(),"direct extraction");
            File collision=new File(custom,"TK Resim/Foto.jpg");
            Files.write(collision.toPath(),new byte[]{99});
            check(e.unzipTo(archive,e,custom,null,FileEngine.Conflict.SKIP).skipped==1,"skip conflict");
            check(Files.readAllBytes(collision.toPath())[0]==99,"skip kept old");
            check(e.unzipTo(archive,e,custom,null,FileEngine.Conflict.RENAME).renamed==1,"rename conflict");
            check(new File(custom,"TK Resim/Foto (1).jpg").isFile(),"renamed file");
            check(e.unzipTo(archive,e,custom,null,FileEngine.Conflict.REPLACE).replaced==1,"replace conflict");
            check(Files.readAllBytes(collision.toPath())[0]==1,"new contents");
            FileEngine.TrashItem backup=e.trashItems().get(0);
            check(Files.readAllBytes(backup.payload.toPath())[0]==99,"replace kept backup");
            e.purge(backup);
            File another=e.mkdir(root,"Başka depolama");
            FileEngine e2=new FileEngine(another);
            check(e.unzipTo(archive,e2,another,"Yeni",FileEngine.Conflict.RENAME).location.equals(new File(another,"Yeni")),"separate destination engine");
            check(archive.isFile(),"source preserved");
            File own=new File(root,"self.zip");
            try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(own))){z.putNextEntry(new ZipEntry("self.zip"));z.write(5);z.closeEntry();}
            byte[] originalZip=Files.readAllBytes(own.toPath());
            denied(()->e.unzipTo(own,e,root,null,FileEngine.Conflict.REPLACE));
            check(Arrays.equals(originalZip,Files.readAllBytes(own.toPath())),"source archive protected");
            File protectedZip=new File(root,"protected.zip");
            try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(protectedZip))){z.putNextEntry(new ZipEntry("Android/obb/game/data"));z.write(2);z.closeEntry();}
            denied(()->e.unzipTo(protectedZip,e,root,null,FileEngine.Conflict.RENAME));
            check(!new File(root,"Android").exists(),"protected ZIP rejected before writes");
            denied(()->e.copy(images,images));
            File dup=e.copy(images,extracted.getParentFile().equals(root)?e.mkdir(root,"Kopya"):root);
            check(new File(dup,"Foto.jpg").isFile(),"folder copy");
            FileEngine.TrashItem t=e.trash(images);
            check(!images.exists()&&e.trashItems().size()==1,"trash");
            e.restore(t);
            check(file.exists()&&e.trashItems().isEmpty(),"restore");
            t=e.trash(images); e.purge(t); check(e.trashItems().isEmpty(),"purge");
            File bad=new File(root,"bad.zip");
            try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(bad))) {
                z.putNextEntry(new ZipEntry("../escape")); z.write(1); z.closeEntry();
            }
            denied(()->e.unzip(bad,root,"bad-out"));
            check(!new File(root,"bad-out").exists(),"no partial extraction");
            denied(()->e.mkdir(root,"../bad"));
            File androidFolder=e.mkdir(root,"Android");
            denied(()->e.trash(androidFolder));
            System.out.println("PASS: search, hidden files, ZIP roundtrip, destination selection, collision handling, protected paths, copy, trash, restore, purge, traversal rejection.");
        } finally {
            try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())) {
                for(Path p:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.deleteIfExists(p);
            }
        }
    }
}
