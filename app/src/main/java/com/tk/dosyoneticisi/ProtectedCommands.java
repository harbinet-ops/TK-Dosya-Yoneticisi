package com.tk.dosyoneticisi;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** Builds only fixed, scoped local-storage operations. No user-supplied shell commands. */
public final class ProtectedCommands {
    public static final String OK = "TK_OK";
    public static final int LIMIT = 256 * 1024;
    private ProtectedCommands() {}
    private static String quote(String s) { return "'" + s.replace("'", "'\"'\"'") + "'"; }
    private static void checkRoot(String root) throws IOException {
        if (root == null || !root.matches("/storage/emulated/[0-9]+"))
            throw new IOException("Yalnızca dahili ortak depolama destekleniyor");
    }
    private static void checkPath(String root,String path,boolean protectedPath) throws IOException {
        checkRoot(root);
        if(path == null || path.length()>4096 || path.indexOf(0)>=0 || path.contains("\n") || path.contains("\r"))
            throw new IOException("Geçersiz yol");
        String prefix=root+"/Android/";
        if(protectedPath) {
            if(!(path.equals(prefix+"obb") || path.startsWith(prefix+"obb/") ||
                 path.equals(prefix+"data") || path.startsWith(prefix+"data/")))
                throw new IOException("Yalnız Android/obb ve Android/data");
        } else {
            if(!path.startsWith(root+"/Download/") || path.substring((root+"/Download/").length()).contains("/"))
                throw new IOException("Aktarım yalnız İndirilenler klasörüne yapılabilir");
        }
        for(String part:path.substring(1).split("/",-1))
            if(part.isEmpty()||part.equals(".")||part.equals("..")) throw new IOException("Geçersiz yol öğesi");
    }
    public static String command(String op,String root,String path,String other) throws IOException {
        if("uid".equals(op)) return "id -u";
        checkPath(root,path,true);
        String p=quote(path);
        String pre="p="+p+"; [ \"$(readlink -f \"$p\")\" = \"$p\" ] || exit 41; ";
        if("list".equals(op)) {
            return pre+"[ -d \"$p\" ] && [ -r \"$p\" ] || exit 42; "+
                "for f in \"$p\"/* \"$p\"/.[!.]* \"$p\"/..?*; do "+
                "[ -L \"$f\" ] && continue; if [ -d \"$f\" ]; then k=D; elif [ -f \"$f\" ]; then k=F; else continue; fi; "+
                "printf '%s:%s\\000' \"$k\" \"${f##*/}\"; done; printf 'TK_OK\\000'";
        }
        if(!"export".equals(op) && !"import".equals(op)) throw new IOException("Bilinmeyen işlem");
        checkPath(root,other,false);
        String src="export".equals(op)?path:other, dst="export".equals(op)?other:path;
        return "s="+quote(src)+"; d="+quote(dst)+"; "+
            "[ -f \"$s\" ] && [ ! -L \"$s\" ] && [ \"$(readlink -f \"$s\")\" = \"$s\" ] || exit 43; "+
            "parent=${d%/*}; [ -d \"$parent\" ] && [ \"$(readlink -f \"$parent\")\" = \"$parent\" ] || exit 44; "+
            "[ ! -e \"$d\" ] && [ ! -L \"$d\" ] || exit 45; "+
            "t=$(mktemp \"$parent/.tk-transfer.XXXXXX\") || exit 46; trap 'rm -f \"$t\"' EXIT; "+
            "cp \"$s\" \"$t\" && cmp -s \"$s\" \"$t\" && mv -n \"$t\" \"$d\" && [ ! -e \"$t\" ] || exit 47; "+
            "printf 'TK_OK\\000'";
    }
    public static String collect(InputStream in) throws IOException {
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        byte[] b=new byte[8192]; int read;
        while((read=in.read(b))!=-1) {
            if (buffer.size()+read>LIMIT) throw new IOException("Liste çok büyük; işlem güvenlik sınırında durduruldu");
            buffer.write(b,0,read);
        }
        return new String(buffer.toByteArray(),StandardCharsets.UTF_8);
    }
    public static String local(String command,boolean root) throws Exception {
        Process p=(root?new ProcessBuilder("su","-c",command):new ProcessBuilder("/system/bin/sh","-c",command)).redirectErrorStream(true).start();
        FutureTask<String> task=new FutureTask<>(()->collect(p.getInputStream()));
        Thread reader=new Thread(task,"tk-storage-reader"); reader.setDaemon(true);reader.start();
        try {
            if(!p.waitFor(120,TimeUnit.SECONDS)) throw new IOException("İşlem zaman aşımına uğradı");
            String result=task.get(3,TimeUnit.SECONDS);
            if(p.exitValue()!=0) throw new IOException("Erişim veya işlem reddedildi ("+p.exitValue()+")");
            return result;
        } finally { if(p.isAlive())p.destroyForcibly();task.cancel(true); }
    }
}
