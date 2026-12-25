package com.tk.dosyoneticisi

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.*
import java.math.BigInteger
import java.security.*
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.*
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The only ADB endpoint is this phone's loopback interface; no remote IP input. */
class TkAdb(private val context:Context) {
    private var manager: LocalManager?=null
    private class LocalManager(private val privateIdentity:PrivateKey,private val publicCert:Certificate):AbsAdbConnectionManager() {
        init { setApi(Build.VERSION.SDK_INT);setTimeout(20,TimeUnit.SECONDS);setHostAddress("127.0.0.1") }
        override fun getPrivateKey()=privateIdentity
        override fun getCertificate()=publicCert
        override fun getDeviceName()="TK Dosya Yoneticisi"
    }
    private fun wrappingKey():SecretKey {
        val store=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        val alias="tk_adb_identity_wrap"
        (store.getKey(alias,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    private fun identity():Pair<PrivateKey,Certificate>{
        val file=AtomicFile(File(context.noBackupFilesDir,"tk_adb_identity"))
        val key=wrappingKey()
        if(file.baseFile.exists()){
            DataInputStream(file.openRead()).use{ input->
                val iv=ByteArray(12);input.readFully(iv)
                val encrypted=input.readBytes()
                val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,iv))}
                DataInputStream(ByteArrayInputStream(cipher.doFinal(encrypted))).use{d->
                    val size=d.readInt(); require(size in 1..8192)
                    val pk=ByteArray(size); d.readFully(pk)
                    val privateKey=KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pk))
                    val cert=CertificateFactory.getInstance("X.509").generateCertificate(d)
                    pk.fill(0);return privateKey to cert
                }
            }
        }
        val pair=KeyPairGenerator.getInstance("RSA").apply{initialize(2048)}.generateKeyPair()
        val now=System.currentTimeMillis()
        val name=X500Name("CN=TK Dosya Yoneticisi")
        val cert=JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(name,BigInteger(128,SecureRandom()).abs().add(BigInteger.ONE),
                Date(now-60000),Date(now+3650L*86400000),name,pair.public)
                .build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private)))
        val payload=ByteArrayOutputStream().also{ b-> DataOutputStream(b).use{d-> val pk=pair.private.encoded;d.writeInt(pk.size);d.write(pk);d.write(cert.encoded);pk.fill(0)} }.toByteArray()
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply{init(Cipher.ENCRYPT_MODE,key)}
        val out=file.startWrite()
        try {out.write(cipher.iv);out.write(cipher.doFinal(payload));file.finishWrite(out)}
        catch(e:Exception){file.failWrite(out);throw e}
        finally{payload.fill(0)}
        return pair.private to cert
    }
    private fun newManager():LocalManager { val (key,cert)=identity();return LocalManager(key,cert) }
    fun pair(port:Int,code:String) {
        require(Build.VERSION.SDK_INT>=30 && port in 1024..65535 && code.matches(Regex("[0-9]{6}"))) {"Geçerli eşleştirme portu ve 6 haneli kod gerekli"}
        newManager().use { if(!it.pair("127.0.0.1",port,code)) error("Eşleştirme başarısız") }
    }
    fun connect(port:Int) {
        require(Build.VERSION.SDK_INT>=30 && port in 1024..65535) {"Geçerli bağlantı portu gerekli"}
        disconnect()
        val m=newManager()
        try {
            if(!m.connect("127.0.0.1",port)) error("Bağlantı kurulamadı")
            manager=m
            // Verify an actual command, not merely successful socket establishment.
            if(execute("id -u").trim()!="2000") error("Beklenen Android hata ayıklama yetkisi doğrulanamadı")
        } catch(e:Exception){disconnect();throw e}
    }
    fun execute(command:String):String {
        val m=manager ?: error("ADB bağlı değil")
        return m.openStream("exec:"+command).use { stream -> ProtectedCommands.collect(stream.openInputStream()) }
    }
    fun disconnect(){ val old=manager;manager=null;runCatching{old?.close()} }
}
