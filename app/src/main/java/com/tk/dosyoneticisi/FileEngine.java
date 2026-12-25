package com.tk.dosyoneticisi;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;

/** Filesystem operations on user-authorized shared storage. Never requests elevated access. */
public final class FileEngine {
    public static final String TRASH = ".tk_trash";
    private static final long MAX_UNPACK = 8L * 1024 * 1024 * 1024;
    private static final int MAX_ENTRIES = 100_000;
    private final File root;
    public FileEngine(File root) throws IOException { this.root = root.getCanonicalFile(); }
    public File root() { return root; }
    private boolean within(File f, File base) { return f.equals(base) || f.toPath().startsWith(base.toPath()); }
    public File safe(File f) throws IOException {
        File abs = f.getAbsoluteFile();
        File canonical = abs.getCanonicalFile();
        if (!within(canonical, root) || !abs.toPath().normalize().equals(canonical.toPath()))
            throw new IOException("Güvenli olmayan dosya yolu");
        return canonical;
    }
    private File visible(File file) throws IOException {
        File f = safe(file);
        if (within(f, new File(root, TRASH))) throw new IOException("Geri dönüşüm alanı");
        String relative = root.toPath().relativize(f.toPath()).toString().replace(File.separatorChar, '/');
        if (relative.equals("Android/data") || relative.startsWith("Android/data/") ||
            relative.equals("Android/obb") || relative.startsWith("Android/obb/"))
            throw new IOException("Android tarafından korunan klasör");
        return f;
    }
    public File accessible(File f) throws IOException { return visible(f); }
    private void ensureMutable(File f) throws IOException {
        if (f.equals(root) || f.equals(new File(root,"Android")))
            throw new IOException("Depolama kökü veya korumalı üst klasör değiştirilemez");
    }
    private static String validName(String name) throws IOException {
        if (name == null || name.trim().isEmpty() || name.equals(".") || name.equals("..") ||
            name.contains("/") || name.contains("\\") || name.indexOf(0) >= 0 || name.equals(TRASH))
            throw new IOException("Geçersiz dosya adı");
        return name;
    }
    private File destination(File dir, String name) throws IOException {
        File d = visible(dir);
        if (!d.isDirectory()) throw new IOException("Hedef klasör bulunamadı");
        File out = visible(new File(d, validName(name)));
        if (out.exists()) throw new IOException("Aynı isimde dosya var: " + name);
        return out;
    }
    public List<File> list(File dir, boolean hidden) throws IOException {
        File[] files = visible(dir).listFiles();
        if (files == null) throw new IOException("Klasöre erişilemiyor");
        List<File> result = new ArrayList<>();
        for (File f : files) {
            if (f.getName().equals(TRASH) || (!hidden && f.getName().startsWith("."))) continue;
            try { safe(f); result.add(f); } catch(IOException ignored) {}
        }
        return result;
    }
    public List<File> search(String query, boolean hidden, int limit, Consumer<File> onVisit) throws IOException {
        if (query.trim().isEmpty()) return Collections.emptyList();
        final String q = query.trim().toLowerCase(Locale.ROOT);
        boolean extension = q.startsWith(".") || q.startsWith("*.");
        String ext = q.startsWith("*") ? q.substring(1) : q;
        List<File> hits = new ArrayList<>();
        walk(root, hidden, f -> {
            onVisit.accept(f);
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!f.equals(root) && (extension ? !f.isDirectory() && n.endsWith(ext) : n.contains(q))) hits.add(f);
            return hits.size() < limit;
        });
        return hits;
    }
    public interface Visitor { boolean visit(File file); }
    public void walk(File start, boolean hidden, Visitor visitor) throws IOException {
        File first = visible(start);
        ArrayDeque<File> todo = new ArrayDeque<>();
        todo.push(first);
        while (!todo.isEmpty()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            File f = todo.pop();
            try { visible(f); } catch (IOException denied) { continue; }
            if (!visitor.visit(f)) return;
            if (!f.isDirectory()) continue;
            File[] children = f.listFiles();
            if (children == null) continue;
            for (File child : children) {
                if (child.getName().equals(TRASH) || (!hidden && child.getName().startsWith("."))) continue;
                if (!Files.isSymbolicLink(child.toPath())) todo.push(child);
            }
        }
    }
    public File mkdir(File dir, String name) throws IOException {
        return Files.createDirectory(destination(dir, name).toPath()).toFile();
    }
    public File rename(File src, String name) throws IOException {
        File s = visible(src);
        ensureMutable(s);
        File d = destination(s.getParentFile(), name);
        return Files.move(s.toPath(), d.toPath()).toFile();
    }
    private void copyRecursive(File src, File dst) throws IOException {
        visible(src);
        if (src.isDirectory()) {
            Files.createDirectory(dst.toPath());
            File[] children = src.listFiles();
            if (children == null) throw new IOException("Klasör okunamadı");
            for (File c : children) copyRecursive(c, new File(dst,c.getName()));
        } else if (src.isFile()) {
            Files.copy(src.toPath(), dst.toPath());
        } else throw new IOException("Desteklenmeyen dosya");
    }
    public File copy(File src, File dir) throws IOException {
        File s = visible(src), d = destination(dir,s.getName());
        if (within(d,s)) throw new IOException("Klasör kendi içine kopyalanamaz");
        File staging = new File(d.getParentFile(), ".tk-copy-" + UUID.randomUUID());
        try { copyRecursive(s,staging); return Files.move(staging.toPath(),d.toPath()).toFile(); }
        finally { if (staging.exists()) removeTree(staging); }
    }
    public File move(File src, File dir) throws IOException {
        File s = visible(src), d = destination(dir,s.getName());
        ensureMutable(s);
        if (within(d,s)) throw new IOException("Geçersiz taşıma");
        // Atomic same-volume move only: never silently copy and delete source.
        return Files.move(s.toPath(),d.toPath(),StandardCopyOption.ATOMIC_MOVE).toFile();
    }
    private static void removeTree(File f) throws IOException {
        if (Files.isSymbolicLink(f.toPath())) { Files.delete(f.toPath()); return; }
        if (f.isDirectory()) {
            File[] kids=f.listFiles();
            if(kids==null) throw new IOException("Klasör okunamadı");
            for(File c:kids) removeTree(c);
        }
        Files.deleteIfExists(f.toPath());
    }
    private File trashDir() throws IOException {
        File dir = safe(new File(root, TRASH));
        if (!dir.exists() && !dir.mkdir()) throw new IOException("Geri dönüşüm kutusu oluşturulamadı");
        if (!dir.isDirectory()) throw new IOException("Geçersiz geri dönüşüm konumu");
        return dir;
    }
    public static final class TrashItem {
        public final File container, original, payload;
        public final long deletedAt;
        TrashItem(File c, File o,long t) { container=c; original=o; payload=new File(c,"data"); deletedAt=t; }
    }
    public TrashItem trash(File src) throws IOException {
        File s=visible(src);
        ensureMutable(s);
        File dir=Files.createDirectory(new File(trashDir(),UUID.randomUUID().toString()).toPath()).toFile();
        TrashItem item=new TrashItem(dir,s,System.currentTimeMillis());
        try {
            try(DataOutputStream out=new DataOutputStream(new FileOutputStream(new File(dir,"meta")))) {
                out.writeUTF(s.getAbsolutePath()); out.writeLong(item.deletedAt);
            }
            Files.move(s.toPath(),item.payload.toPath(),StandardCopyOption.ATOMIC_MOVE);
            return item;
        } catch(IOException ex) {
            if (!item.payload.exists()) removeTree(dir);
            throw ex;
        }
    }
    public List<TrashItem> trashItems() throws IOException {
        File dir=safe(new File(root,TRASH));
        if(!dir.exists()) return Collections.emptyList();
        File[] entries=dir.listFiles();
        if(entries==null) throw new IOException("Geri dönüşüm kutusu okunamadı");
        List<TrashItem> items=new ArrayList<>();
        for(File f:entries) {
            try {
                safe(f); safe(new File(f,"meta")); safe(new File(f,"data"));
                // Only our own UUID containers, never unrelated directories.
                UUID.fromString(f.getName());
                try(DataInputStream in=new DataInputStream(new FileInputStream(new File(f,"meta")))) {
                    File origin=visible(new File(in.readUTF()));
                    TrashItem t=new TrashItem(f,origin,in.readLong());
                    if(t.payload.exists() && !origin.equals(root)) items.add(t);
                }
            } catch(Exception ignored) {}
        }
        items.sort((a,b)->Long.compare(b.deletedAt,a.deletedAt));
        return items;
    }
    public void restore(TrashItem item) throws IOException {
        File original=visible(item.original);
        File target=destination(original.getParentFile(),original.getName());
        safe(item.payload);
        Files.move(item.payload.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE);
        removeTree(item.container);
    }
    public void purge(TrashItem item) throws IOException {
        File c=safe(item.container);
        if (!c.getParentFile().equals(safe(new File(root,TRASH)))) throw new IOException("Geçersiz öğe");
        removeTree(c);
    }
    public int purgeExpired(long now,int days) throws IOException {
        if(days<=0) return 0;
        int count=0;
        for(TrashItem item:trashItems()) if(now-item.deletedAt>=days*86_400_000L) { purge(item); count++; }
        return count;
    }
    public File zip(List<File> sources, File dir,String name) throws IOException {
        if(sources.isEmpty()) throw new IOException("Dosya seçilmedi");
        File out=destination(dir,name);
        File tmp=new File(out.getParentFile(),".tk-zip-"+UUID.randomUUID());
        try {
            try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
                Set<String> names=new HashSet<>();
                for(File src:sources) {
                    File s=visible(src);
                    if(within(out,s)) throw new IOException("Arşiv kaynak klasörün içine yazılamaz");
                    if(!names.add(s.getName())) throw new IOException("Aynı isimli kaynak");
                    zipEntry(zip,s,s.getName());
                }
            }
            return Files.move(tmp.toPath(),out.toPath()).toFile();
        } finally { if(tmp.exists()) Files.deleteIfExists(tmp.toPath()); }
    }
    private void zipEntry(ZipOutputStream out, File file,String name) throws IOException {
        visible(file);
        if(file.isDirectory()) {
            out.putNextEntry(new ZipEntry(name+"/")); out.closeEntry();
            File[] kids=file.listFiles();
            if(kids==null) throw new IOException("Klasör okunamadı");
            for(File c:kids) zipEntry(out,c,name+"/"+c.getName());
        } else if(file.isFile()) {
            out.putNextEntry(new ZipEntry(name));
            try(InputStream in=new BufferedInputStream(new FileInputStream(file))) { stream(in,out,Long.MAX_VALUE); }
            out.closeEntry();
        } else throw new IOException("Desteklenmeyen dosya");
    }
    private static long stream(InputStream in,OutputStream out,long allowed) throws IOException {
        byte[] buffer=new byte[64*1024]; long total=0; int n;
        while((n=in.read(buffer))!=-1) {
            if(n>allowed-total) throw new IOException("Arşiv boyut güvenlik sınırı aşıldı");
            out.write(buffer,0,n); total+=n;
        }
        return total;
    }
    public File unzip(File archive,File dir,String folder) throws IOException {
        File out=destination(dir,folder);
        return unzipTo(archive,this,out.getParentFile(),folder,Conflict.RENAME).location;
    }
    public enum Conflict { SKIP, RENAME, REPLACE }
    public static final class Extraction {
        public final File location;
        public final int extracted, skipped, renamed, replaced;
        Extraction(File location,int extracted,int skipped,int renamed,int replaced) {
            this.location=location; this.extracted=extracted; this.skipped=skipped; this.renamed=renamed; this.replaced=replaced;
        }
    }
    private static final class ExtractionPlan {
        final File staged, target;
        final boolean replace, renamed;
        TrashItem backup;
        boolean moved;
        ExtractionPlan(File staged,File target,boolean replace,boolean renamed) {
            this.staged=staged;this.target=target;this.replace=replace;this.renamed=renamed;
        }
    }
    private void validateTree(File staged,File target) throws IOException {
        visible(target);
        if(staged.isDirectory()) {
            File[] children=staged.listFiles();
            if(children==null) throw new IOException("Arşiv klasörü okunamadı");
            for(File c:children) validateTree(c,new File(target,c.getName()));
        }
    }
    private File uniqueTarget(File requested,boolean directory,Set<File> reserved) throws IOException {
        String name=requested.getName();
        int dot=directory?-1:name.lastIndexOf('.');
        String stem=dot>0?name.substring(0,dot):name, suffix=dot>0?name.substring(dot):"";
        for(int i=1;i<=10000;i++){
            File candidate=visible(new File(requested.getParentFile(),stem+" ("+i+")"+suffix));
            if(!candidate.exists()&&!reserved.contains(candidate))return candidate;
        }
        throw new IOException("Benzersiz dosya adı oluşturulamadı");
    }
    private void plan(File staged,File target,File source,Conflict conflict,boolean merge,
                      Set<File> reserved,List<ExtractionPlan> plans,int[] skipped) throws IOException {
        target=visible(target);
        if(target.exists()&&merge&&target.isDirectory()&&staged.isDirectory()){
            File[] children=staged.listFiles();
            if(children==null)throw new IOException("Arşiv klasörü okunamadı");
            for(File child:children)reserved.add(new File(target,child.getName()));
            for(File child:children)plan(child,new File(target,child.getName()),source,conflict,true,reserved,plans,skipped);
            return;
        }
        boolean replace=false,renamed=false;
        if(target.exists()){
            if(conflict==Conflict.SKIP){skipped[0]++;return;}
            if(conflict==Conflict.RENAME){target=uniqueTarget(target,staged.isDirectory(),reserved);renamed=true;}
            else{
                ensureMutable(target);
                if(within(source,target))throw new IOException("Kaynak arşivin üzerine yazılamaz");
                replace=true;
            }
        }
        validateTree(staged,target);
        reserved.add(target);
        plans.add(new ExtractionPlan(staged,target,replace,renamed));
    }
    /** Inspect the complete archive in a destination-volume staging area before changing user files. */
    public Extraction unzipTo(File archive,FileEngine targetEngine,File dir,String folder,Conflict conflict) throws IOException {
        File source=visible(archive), destination=targetEngine.visible(dir);
        if(!source.isFile()||!destination.isDirectory())throw new IOException("Arşiv veya hedef klasör bulunamadı");
        Objects.requireNonNull(conflict);
        File requested=folder==null?destination:targetEngine.visible(new File(destination,validName(folder)));
        File staging=Files.createDirectory(new File(destination,".tk-unzip-"+UUID.randomUUID()).toPath()).toFile();
        List<ExtractionPlan> plans=new ArrayList<>();
        int[] skipped={0};
        Set<File> reserved=new HashSet<>();
        try {
            unpack(source,staging,destination);
            if(folder==null){
                File[] children=staging.listFiles();
                if(children==null)throw new IOException("Arşiv okunamadı");
                for(File child:children)reserved.add(new File(destination,child.getName()));
                for(File child:children)targetEngine.plan(child,new File(destination,child.getName()),source,conflict,true,reserved,plans,skipped);
            }else targetEngine.plan(staging,requested,source,conflict,false,reserved,plans,skipped);
            int renamed=0,replaced=0;
            try {
                for(ExtractionPlan item:plans){
                    targetEngine.visible(item.target);
                    if(item.replace){item.backup=targetEngine.trash(item.target);replaced++;}
                    Files.move(item.staged.toPath(),item.target.toPath());
                    item.moved=true;
                    if(item.renamed)renamed++;
                }
            }catch(IOException|RuntimeException failure){
                // Best-effort rollback; old contents remain recoverable in the trash if rollback fails.
                for(int i=plans.size()-1;i>=0;i--){
                    ExtractionPlan item=plans.get(i);
                    try{
                        if(item.moved)Files.move(item.target.toPath(),item.staged.toPath());
                        if(item.backup!=null)targetEngine.restore(item.backup);
                    }catch(IOException|RuntimeException rollback){failure.addSuppressed(rollback);}
                }
                if(failure.getSuppressed().length>0)throw new IOException("Çıkartma tamamlanamadı; bazı öğeler hedefte veya geri dönüşüm kutusunda kalmış olabilir.",failure);
                throw failure;
            }
            File location=folder!=null&&!plans.isEmpty()?plans.get(0).target:requested;
            return new Extraction(location,plans.size(),skipped[0],renamed,replaced);
        }finally{if(staging.exists())removeTree(staging);}
    }
    private void unpack(File source,File staging,File dir) throws IOException {
        long limit=Math.min(MAX_UNPACK,Math.max(0,dir.getUsableSpace()-32L*1024*1024)); long total=0;
        int entries=0;
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(new FileInputStream(source)))) {
                ZipEntry e;
                while((e=zip.getNextEntry())!=null) {
                    if(++entries>MAX_ENTRIES) throw new IOException("Arşiv çok fazla öğe içeriyor");
                    String n=e.getName();
                    if(n.isEmpty() || n.startsWith("/") || n.contains("\\") || n.contains(":") || Arrays.asList(n.split("/")).contains(".."))
                        throw new IOException("Güvenli olmayan arşiv yolu");
                    File dest=new File(staging,n).getCanonicalFile();
                    if(!within(dest,staging)||dest.equals(staging)) throw new IOException("Güvenli olmayan arşiv yolu");
                    if(e.isDirectory()) {
                        Files.createDirectories(dest.toPath());
                        if (zip.read() != -1) throw new IOException("Geçersiz ZIP klasör girdisi");
                    }
                    else {
                        Files.createDirectories(dest.getParentFile().toPath());
                        try(OutputStream os=Files.newOutputStream(dest.toPath(),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)) {
                            total+=stream(zip,os,limit-total);
                        }
                    }
                    zip.closeEntry();
                }
            }
        if(entries==0) throw new IOException("Geçerli, boş olmayan ZIP bulunamadı");
    }
}
