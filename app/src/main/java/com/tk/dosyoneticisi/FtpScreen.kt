package com.tk.dosyoneticisi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPSClient
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.nio.file.Files
import java.security.KeyStore
import javax.net.ssl.TrustManagerFactory

private fun wifiAddress(context:Context):Pair<Inet4Address,Int>{
    val cm=context.getSystemService(ConnectivityManager::class.java)
    val network=cm.activeNetwork?:error("Önce bir Wi-Fi ağına bağlanın.")
    val capabilities=cm.getNetworkCapabilities(network)?:error("Wi-Fi ağı bulunamadı.")
    require(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){"Yerel FTP sunucusu için Wi-Fi kullanın; VPN'i kapatın."}
    val link=cm.getLinkProperties(network)?.linkAddresses?.firstOrNull{it.address is Inet4Address}?:error("Wi-Fi IPv4 adresi bulunamadı.")
    return (link.address as Inet4Address) to link.prefixLength
}

private fun ftpName(name:String):String{
    require(name.isNotBlank()&&name!="."&&name!=".."&&!name.startsWith(".")&&name.length<=255&&name.none{it=='/'||it=='\\'||it=='\r'||it=='\n'||it=='\u0000'}){"Desteklenmeyen dosya adı."}
    return name
}

@Composable
fun FtpScreen(roots:List<File>){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val scope=rememberCoroutineScope()
    var mode by remember{mutableIntStateOf(0)}
    var shareDir by remember{mutableStateOf(File(roots.first(),"Download").takeIf{it.isDirectory}?:roots.first())}
    var writable by remember{mutableStateOf(false)}
    var server by remember{mutableStateOf<LocalFtpServer?>(null)}
    val serverHandle=remember{java.util.concurrent.atomic.AtomicReference<LocalFtpServer?>(null)}
    var serverUrl by remember{mutableStateOf("")}
    var host by remember{mutableStateOf("")}
    var port by remember{mutableStateOf("21")}
    var user by remember{mutableStateOf("")}
    var password by remember{mutableStateOf("")}
    var tls by remember{mutableStateOf(true)}
    var plainConfirmed by remember{mutableStateOf(false)}
    var client by remember{mutableStateOf<FTPClient?>(null)}
    var connected by remember{mutableStateOf(false)}
    var remotePath by remember{mutableStateOf("/")}
    var remoteFiles by remember{mutableStateOf(emptyList<FTPFile>())}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf<String?>(null)}
    var picker by remember{mutableStateOf<String?>(null)}
    var download by remember{mutableStateOf<FTPFile?>(null)}
    fun closeConnections(){
        serverHandle.getAndSet(null)?.close();server=null;serverUrl=""
        val c=client;client=null;connected=false;remoteFiles=emptyList()
        runCatching{c?.disconnect()};password="";busy=false
    }
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)closeConnections()}
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer);closeConnections()}
    }
    fun task(work:suspend ()->Unit){
        if(busy)return
        busy=true;message=null
        scope.launch{
            try{work()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){message=e.message?:"FTP işlemi başarısız"}
            finally{busy=false}
        }
    }
    suspend fun reload(c:FTPClient){
        val result=withContext(Dispatchers.IO){
            val list=c.listFiles().filter{it.name!="."&&it.name!=".."&&!it.isSymbolicLink&&(it.isDirectory||it.isFile)}.sortedWith(compareBy<FTPFile>{!it.isDirectory}.thenBy{it.name.lowercase()})
            require(c.replyCode in 200..299){"Uzak klasör listelenemedi."}
            (c.printWorkingDirectory()?:"/") to list
        }
        if(client===c){remotePath=result.first;remoteFiles=result.second}
    }
    fun connect(){
        if(busy||connected)return
        val target=host.trim()
        val p=port.toIntOrNull()
        if(target.isEmpty()||target.contains('/')||target.contains(' ')||p==null||p !in 1..65535||user.isBlank()||user.any{it=='\r'||it=='\n'}||password.any{it=='\r'||it=='\n'}){
            message="Sunucu adresi, port ve kullanıcı adı girin.";return
        }
        val c:FTPClient=if(tls)FTPSClient(false) else FTPClient()
        client=c
        val login=user;val secret=password;val secure=tls
        task{
            try{
                withContext(Dispatchers.IO){
                    c.connectTimeout=10000
                    c.defaultTimeout=15000
                    c.controlEncoding="UTF-8"
                    if(c is FTPSClient){
                        val tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                        tm.init(null as KeyStore?)
                        c.setTrustManager(tm.trustManagers.first())
                        c.setEndpointCheckingEnabled(true)
                    }
                    c.connect(target,p)
                    c.soTimeout=30000
                    c.setDataTimeout(java.time.Duration.ofSeconds(30))
                    require(c.replyCode in 200..299&&c.login(login,secret)){"FTP oturumu açılamadı."}
                    if(secure&&c is FTPSClient){c.execPBSZ(0);c.execPROT("P")}
                    c.enterLocalPassiveMode()
                    c.setFileType(FTP.BINARY_FILE_TYPE)
                }
                if(client!==c){withContext(Dispatchers.IO){runCatching{c.disconnect()}};return@task}
                reload(c);connected=true;password="";message="Bağlandı"
            }catch(e:Exception){withContext(NonCancellable+Dispatchers.IO){runCatching{c.disconnect()}};if(client===c){client=null;connected=false};throw e}
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedButton(enabled=mode!=0&&!busy,onClick={closeConnections();mode=0},modifier=Modifier.weight(1f)){Icon(Icons.Default.Wifi,null);Spacer(Modifier.width(5.dp));Text("FTP sunucu")}
            OutlinedButton(enabled=mode!=1&&!busy,onClick={closeConnections();mode=1},modifier=Modifier.weight(1f)){Icon(Icons.Default.CloudDownload,null);Spacer(Modifier.width(5.dp));Text("FTP istemci")}
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let{Text(it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)}
        if(mode==0){
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text("Wi-Fi üzerinden dosya aktarımı",style=MaterialTheme.typography.titleLarge)
                Text("Yalnız seçilen klasör, aynı Wi-Fi ağındaki parola bilen cihazlara açılır. FTP şifreli değildir; güvenmediğiniz ağda kullanmayın.")
                OutlinedButton(enabled=server==null&&!busy,onClick={picker="share"},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.FolderOpen,null);Spacer(Modifier.width(8.dp));Text("Klasör seç")}
                Text(shareDir.path,style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=writable,onCheckedChange={writable=it},enabled=server==null&&!busy)
                    Text("Dosya yüklemeye izin ver (üzerine yazma yok)")
                }
                if(server==null){
                    Button(enabled=!busy,onClick={
                        task{
                            val (ip,prefix)=wifiAddress(context)
                            val dir=shareDir
                            try{
                                val allowWrite=writable
                                val s=withContext(Dispatchers.IO){
                                    LocalFtpServer(DeviceStorage.engine(context,dir),dir,ip,prefix,allowWrite,2121).also{serverHandle.set(it)}
                                }
                                if(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)&&serverHandle.get()===s){
                                    server=s;serverUrl="ftp://"+ip.hostAddress+":"+s.port()
                                }else{serverHandle.compareAndSet(s,null);s.close()}
                            }catch(e:CancellationException){serverHandle.getAndSet(null)?.close();throw e}
                        }
                    },modifier=Modifier.fillMaxWidth()){Text("Sunucuyu başlat")}
                }else{
                    val s=server!!
                    Card{Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text("Sunucu açık",style=MaterialTheme.typography.titleMedium)
                        Text(serverUrl);Text("Kullanıcı: tk");Text("Parola: "+s.password)
                        OutlinedButton(onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("FTP adresi",serverUrl))}){Text("Adresi kopyala")}
                        Text("Bilgisayardaki FTP istemcisinden bu adres ve bilgilerle bağlanın. Ekrandan ayrılınca bağlantı kapanır.",style=MaterialTheme.typography.bodySmall)
                    }}
                    Button(onClick={closeConnections()},modifier=Modifier.fillMaxWidth()){Text("Sunucuyu durdur")}
                }
            }
        }else if(!connected){
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("FTP sunucusuna bağlan",style=MaterialTheme.typography.titleLarge)
                OutlinedTextField(host,{host=it},label={Text("Sunucu (IP veya alan adı)")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
                OutlinedTextField(port,{port=it.filter(Char::isDigit).take(5)},label={Text("Port")},singleLine=true,enabled=!busy,keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),modifier=Modifier.fillMaxWidth())
                OutlinedTextField(user,{user=it},label={Text("Kullanıcı adı")},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
                OutlinedTextField(password,{password=it},label={Text("Parola")},singleLine=true,enabled=!busy,visualTransformation=PasswordVisualTransformation(),modifier=Modifier.fillMaxWidth())
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(tls,{tls=it;plainConfirmed=false},enabled=!busy);Text("FTPS (TLS şifreli, önerilen)")}
                if(!tls){
                    Text("Düz FTP parola ve dosyaları şifrelemez.",color=MaterialTheme.colorScheme.error)
                    Row(verticalAlignment=Alignment.CenterVertically){Checkbox(plainConfirmed,{plainConfirmed=it},enabled=!busy);Text("Yalnız güvendiğim ağda devam et")}
                }
                Button(enabled=!busy&&(tls||plainConfirmed),onClick={connect()},modifier=Modifier.fillMaxWidth()){Text("Bağlan")}
            }
        }else{
            Text(remotePath,style=MaterialTheme.typography.bodySmall)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                TextButton(enabled=!busy,onClick={val c=client?:return@TextButton;task{withContext(Dispatchers.IO){require(c.changeToParentDirectory()){"Üst klasöre gidilemedi"}};reload(c)}}){Icon(Icons.Default.ArrowUpward,null);Text("Üst")}
                TextButton(enabled=!busy,onClick={picker="upload"}){Icon(Icons.Default.Upload,null);Text("Yükle")}
                TextButton(enabled=!busy,onClick={val c=client?:return@TextButton;task{reload(c)}}){Icon(Icons.Default.Refresh,null);Text("Yenile")}
                Spacer(Modifier.weight(1f))
                TextButton(enabled=!busy,onClick={closeConnections()}){Text("Kapat")}
            }
            LazyColumn(Modifier.weight(1f)){
                items(remoteFiles){f->
                    ListItem(headlineContent={Text(f.name,maxLines=1,overflow=TextOverflow.Ellipsis)},
                        leadingContent={Icon(if(f.isDirectory)Icons.Default.Folder else Icons.Default.InsertDriveFile,null)},
                        trailingContent={Icon(if(f.isDirectory)Icons.Default.ChevronRight else Icons.Default.Download,"İndir")},
                        modifier=Modifier.clickable(enabled=!busy){
                            if(f.isDirectory){val c=client?:return@clickable;task{val n=ftpName(f.name);withContext(Dispatchers.IO){require(c.changeWorkingDirectory(n)){"Klasör açılamadı"}};reload(c)}}
                            else{download=f;picker="download"}
                        })
                }
            }
        }
    }
    picker?.let{kind->
        FtpLocalPicker(roots,shareDir,kind=="upload",onDismiss={picker=null}){chosen->
            picker=null
            when(kind){
                "share"->shareDir=chosen
                "upload"->{
                    val c=client
                    if(c!=null)task{
                        withContext(Dispatchers.IO){
                            val input=DeviceStorage.engine(context,chosen).accessible(chosen)
                            val name=ftpName(input.name)
                            require(c.listFiles(name).isEmpty()){ "Uzak sunucuda aynı isim var." }
                            require(c.replyCode in 200..299||c.replyCode==550){"Uzak dosya kontrolü başarısız."}
                            input.inputStream().buffered().use{require(c.storeFile(name,it)){"Dosya yüklenemedi."}}
                        }
                        reload(c);message="Dosya yüklendi"
                    }
                }
                "download"->{
                    val c=client;val remote=download
                    if(c!=null&&remote!=null)task{
                        withContext(Dispatchers.IO){
                            val engine=DeviceStorage.engine(context,chosen)
                            val filename=ftpName(remote.name)
                            val out=engine.accessible(File(chosen,filename))
                            require(!out.exists()){"Aynı isimli yerel dosya var."}
                            require(remote.size<=chosen.usableSpace-32L*1024*1024){"Yeterli alan yok."}
                            val temp=Files.createTempFile(chosen.toPath(),".tk-ftp-",".part").toFile()
                            try{
                                val maxBytes=minOf(8L*1024*1024*1024,(chosen.usableSpace-32L*1024*1024).coerceAtLeast(0))
                                temp.outputStream().buffered().use{stream->
                                    val bounded=object:java.io.OutputStream(){
                                        var written=0L
                                        override fun write(b:Int){if(++written>maxBytes)throw IOException("İndirme boyut sınırı");stream.write(b)}
                                        override fun write(b:ByteArray,off:Int,len:Int){written+=len;if(written>maxBytes)throw IOException("İndirme boyut sınırı");stream.write(b,off,len)}
                                    }
                                    require(c.retrieveFile(filename,bounded)){"Dosya indirilemedi."}
                                }
                                require(c.isConnected){"Bağlantı kapatıldı."}
                                Files.move(temp.toPath(),out.toPath())
                            }finally{Files.deleteIfExists(temp.toPath())}
                        }
                        message="Dosya indirildi: "+chosen.path
                    }
                }
            }
        }
    }
}

@Composable
private fun FtpLocalPicker(roots:List<File>,initial:File,chooseFile:Boolean,onDismiss:()->Unit,onSelect:(File)->Unit){
    val context=LocalContext.current
    var current by remember{mutableStateOf(initial)}
    var entries by remember{mutableStateOf(emptyList<File>())}
    var error by remember{mutableStateOf<String?>(null)}
    var loading by remember{mutableStateOf(true)}
    LaunchedEffect(current){
        loading=true;entries=emptyList();error=null
        try{entries=withContext(Dispatchers.IO){val engine=DeviceStorage.engine(context,current);engine.list(current,false).filter{f->runCatching{engine.accessible(f)}.isSuccess&&(f.isDirectory||chooseFile&&f.isFile)}.sortedWith(compareBy<File>{!it.isDirectory}.thenBy{it.name.lowercase()})}}
        catch(e:CancellationException){throw e}
        catch(e:Exception){error=e.message?:"Klasöre erişilemiyor"}
        finally{loading=false}
    }
    Dialog(onDismissRequest=onDismiss){
        Surface(shape=MaterialTheme.shapes.extraLarge){
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(if(chooseFile)"Yüklenecek dosyayı seç" else "Klasör seç",style=MaterialTheme.typography.titleLarge)
                Text(current.path,style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton(enabled=current !in roots,onClick={current=current.parentFile?:roots.first()}){Text("Üst klasör")}
                    var menu by remember{mutableStateOf(false)}
                    Box{TextButton(onClick={menu=true}){Text("Depolama")};DropdownMenu(menu,{menu=false}){roots.forEachIndexed{i,r->DropdownMenuItem(text={Text(if(i==0)"Dahili" else r.name)},onClick={current=r;menu=false})}}}
                }
                if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                LazyColumn(Modifier.heightIn(min=100.dp,max=320.dp)){
                    items(entries,key={it.path}){f->
                        ListItem(headlineContent={Text(f.name,maxLines=1,overflow=TextOverflow.Ellipsis)},leadingContent={Icon(if(f.isDirectory)Icons.Default.Folder else Icons.Default.InsertDriveFile,null)},modifier=Modifier.clickable{if(f.isDirectory)current=f else onSelect(f)})
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                    TextButton(onClick=onDismiss){Text("Vazgeç")}
                    if(!chooseFile)Button(enabled=!loading&&error==null,onClick={onSelect(current)}){Text("Seç")}
                }
            }
        }
    }
}
