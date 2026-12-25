package com.tk.dosyoneticisi;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.*;

/** Read-only by default. Password-protected passive FTP, scoped to one shared folder and Wi-Fi subnet. */
public final class LocalFtpServer implements AutoCloseable {
    private final FileEngine engine;
    private final File folder;
    private final Inet4Address address;
    private final int prefix;
    private final boolean writable;
    private final ServerSocket server;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile Socket control,data;
    private volatile ServerSocket passive;
    private volatile boolean closed;
    public final String password;
    public LocalFtpServer(FileEngine engine,File directory,Inet4Address address,int prefix,boolean writable,int port) throws IOException{
        this.engine=engine;this.folder=engine.accessible(directory);this.address=address;this.prefix=prefix;this.writable=writable;
        if(!folder.isDirectory()||prefix<8||prefix>32||address.isAnyLocalAddress()||address.isLoopbackAddress())throw new IOException("Geçerli bir Wi-Fi ağı ve klasör seçin");
        byte[] secret=new byte[12];new SecureRandom().nextBytes(secret);
        password=Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        server=new ServerSocket();server.setReuseAddress(false);server.bind(new InetSocketAddress(address,port),2);
        worker.execute(()->{
            while(!closed){
                try(Socket client=server.accept()){
                    if(!sameSubnet(client.getInetAddress()))continue;
                    control=client;if(closed)continue;client.setSoTimeout(90000);session(client);
                }catch(IOException|RuntimeException ignored){}finally{control=null;closeData();}
            }
        });
    }
    public int port(){return server.getLocalPort();}
    private boolean sameSubnet(InetAddress peer){
        byte[] a=address.getAddress(),b=peer.getAddress();
        if(b.length!=4)return false;
        for(int i=0;i<prefix;i++)if(((a[i/8]^b[i/8])&(0x80>>(i%8)))!=0)return false;
        return true;
    }
    private File resolve(File current,String path) throws IOException{
        if(path.indexOf('\0')>=0||path.contains("\\"))throw new IOException("Geçersiz yol");
        Path p=(path.startsWith("/")?folder.toPath().resolve(path.substring(1)):current.toPath().resolve(path)).normalize();
        if(!p.startsWith(folder.toPath()))throw new IOException("Klasör dışına çıkılamaz");
        for(Path part:folder.toPath().relativize(p))if(part.toString().startsWith("."))throw new IOException("Gizli dosyalara FTP erişimi yok");
        return engine.accessible(p.toFile());
    }
    private String remote(File current){String p=folder.toPath().relativize(current.toPath()).toString().replace(File.separatorChar,'/');return "/"+p;}
    private static void reply(BufferedWriter out,String message)throws IOException{out.write(message+"\r\n");out.flush();}
    private static String commandLine(BufferedReader in)throws IOException{
        StringBuilder s=new StringBuilder();
        for(int ch;(ch=in.read())!=-1;){if(ch=='\n')return s.toString();if(ch!='\r')s.append((char)ch);if(s.length()>4096)throw new IOException("FTP command too long");}
        return null;
    }
    private void closeData(){
        try{if(passive!=null)passive.close();}catch(IOException ignored){}passive=null;
        try{if(data!=null)data.close();}catch(IOException ignored){}data=null;
    }
    private Socket acceptData(Socket client)throws IOException{
        if(passive==null)throw new IOException("PASV required");
        ServerSocket listener=passive;
        try{
            Socket s=listener.accept();
            if(!s.getInetAddress().equals(client.getInetAddress())){s.close();throw new IOException("Unexpected data peer");}
            data=s;if(closed){s.close();throw new IOException("Closed");}s.setSoTimeout(30000);return s;
        }finally{listener.close();passive=null;}
    }
    private void session(Socket client)throws IOException{
        BufferedReader in=new BufferedReader(new InputStreamReader(client.getInputStream(),StandardCharsets.UTF_8));
        BufferedWriter out=new BufferedWriter(new OutputStreamWriter(client.getOutputStream(),StandardCharsets.UTF_8));
        File current=folder;boolean authenticated=false,user=false;int attempts=0;
        reply(out,"220 TK FTP ready");
        for(String line;(line=commandLine(in))!=null&&!closed;){
            int sep=line.indexOf(' ');String cmd=(sep<0?line:line.substring(0,sep)).toUpperCase(Locale.ROOT);
            String arg=sep<0?"":line.substring(sep+1);
            if(cmd.equals("QUIT")){reply(out,"221 Bye");return;}
            if(cmd.equals("USER")){user=arg.equals("tk");authenticated=false;reply(out,"331 Password required");continue;}
            if(cmd.equals("PASS")){
                authenticated=user&&java.security.MessageDigest.isEqual(password.getBytes(StandardCharsets.UTF_8),arg.getBytes(StandardCharsets.UTF_8));
                reply(out,authenticated?"230 Login OK":"530 Login incorrect");
                if(!authenticated&&++attempts>=3)return;
                continue;
            }
            if(cmd.equals("FEAT")){reply(out,"211-Features\r\n UTF8\r\n EPSV\r\n MLSD\r\n SIZE\r\n211 End");continue;}
            if(cmd.equals("OPTS")&&arg.equalsIgnoreCase("UTF8 ON")){reply(out,"200 UTF8 enabled");continue;}
            if(!authenticated){reply(out,"530 Login first");continue;}
            try{
                switch(cmd){
                    case "SYST":reply(out,"215 UNIX Type: L8");break;
                    case "TYPE":reply(out,"200 Type set");break;
                    case "NOOP":reply(out,"200 OK");break;
                    case "PWD":case "XPWD":reply(out,"257 \""+remote(current).replace("\"","\"\"")+"\"");break;
                    case "CWD":case "CDUP":{
                        File next=resolve(current,cmd.equals("CDUP")?"..":arg);
                        if(!next.isDirectory())throw new IOException("Not a directory");
                        current=next;reply(out,"250 Directory changed");break;
                    }
                    case "PASV":case "EPSV":{
                        closeData();passive=new ServerSocket();passive.bind(new InetSocketAddress(address,0),1);passive.setSoTimeout(12000);
                        int p=passive.getLocalPort();
                        if(cmd.equals("EPSV"))reply(out,"229 Entering Extended Passive Mode (|||"+p+"|)");
                        else reply(out,"227 Entering Passive Mode ("+address.getHostAddress().replace('.',',')+","+(p/256)+","+(p%256)+")");
                        break;
                    }
                    case "SIZE":{
                        File f=resolve(current,arg);if(!f.isFile())throw new IOException("Not a file");reply(out,"213 "+f.length());break;
                    }
                    case "LIST":case "NLST":case "MLSD":{
                        File dir=arg.isEmpty()||arg.startsWith("-")?current:resolve(current,arg);
                        List<File> files=engine.list(dir,false);reply(out,"150 Opening data connection");
                        try(Socket ds=acceptData(client);BufferedWriter listing=new BufferedWriter(new OutputStreamWriter(ds.getOutputStream(),StandardCharsets.UTF_8))){
                            for(File f:files){
                                try{engine.accessible(f);}catch(IOException blocked){continue;}
                                String name=f.getName();if(name.contains("\r")||name.contains("\n"))continue;
                                String item=cmd.equals("NLST")?name:cmd.equals("MLSD")?"type="+(f.isDirectory()?"dir":"file")+";size="+f.length()+"; "+name:
                                    (f.isDirectory()?"drwxr-xr-x":"-rw-r--r--")+" 1 tk tk "+f.length()+" Jan 01 2024 "+name;
                                listing.write(item+"\r\n");
                            }
                        }finally{closeData();}
                        reply(out,"226 List complete");break;
                    }
                    case "RETR":{
                        File f=resolve(current,arg);if(!f.isFile())throw new IOException("Not a file");
                        reply(out,"150 Opening data connection");
                        try(Socket ds=acceptData(client);InputStream src=new BufferedInputStream(new FileInputStream(f));OutputStream dst=ds.getOutputStream()){copy(src,dst,Long.MAX_VALUE);}
                        finally{closeData();}
                        reply(out,"226 Transfer complete");break;
                    }
                    case "STOR":{
                        if(!writable)throw new IOException("Read only");
                        File f=resolve(current,arg);
                        if(f.exists()||f.getName().startsWith(".")||!f.getParentFile().isDirectory())throw new IOException("File exists or invalid name");
                        File tmp=Files.createTempFile(f.getParentFile().toPath(),".tk-ftp-",".part").toFile();
                        try{
                            reply(out,"150 Opening data connection");
                            try(Socket ds=acceptData(client);InputStream src=ds.getInputStream();OutputStream dst=new BufferedOutputStream(new FileOutputStream(tmp))){
                                copy(src,dst,Math.min(8L*1024*1024*1024,Math.max(0,f.getParentFile().getUsableSpace()-32L*1024*1024)));
                            }finally{closeData();}
                            if(closed)throw new IOException("Closed");
                            engine.accessible(f);Files.move(tmp.toPath(),f.toPath());reply(out,"226 Transfer complete");
                        }finally{Files.deleteIfExists(tmp.toPath());}
                        break;
                    }
                    case "MKD":{
                        if(!writable)throw new IOException("Read only");
                        File f=resolve(current,arg);engine.mkdir(f.getParentFile(),f.getName());reply(out,"257 \""+remote(f).replace("\"","\"\"")+"\" created");break;
                    }
                    default:reply(out,"502 Command not supported");
                }
            }catch(IOException|RuntimeException error){closeData();reply(out,"550 Operation refused or transfer failed");}
        }
    }
    private static void copy(InputStream src,OutputStream dst,long limit)throws IOException{
        byte[] buf=new byte[65536];long count=0;int read;
        while((read=src.read(buf))!=-1){count+=read;if(count>limit)throw new IOException("Transfer limit");dst.write(buf,0,read);}
    }
    @Override public void close(){
        closed=true;try{server.close();}catch(IOException ignored){}
        try{if(control!=null)control.close();}catch(IOException ignored){}
        closeData();worker.shutdownNow();
    }
}
