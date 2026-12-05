package jp.poc.gnssvio.net

import android.content.Context
import java.net.InetAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

/**
 * AWS IoT Core 接続用の TLS 設定。
 * infra/aws/setup.ps1 がアプリの assets/aws/ に置いたファイル（Git 管理外）を読む。
 *   endpoint.txt / client-id.txt / AmazonRootCA1.pem / device-cert.pem / device-key.pk8 (PKCS#8 DER)
 */
class AwsTls private constructor(
    val endpoint: String,
    val clientId: String,
    private val context: SSLContext,
) {
    /** clientId は "gnssvio-<device>"。IoT ポリシーで送信先トピックが gnssvio/<device>/ 配下に限定されている */
    val deviceId: String get() = clientId.removePrefix("gnssvio-")

    /** port 443 の場合は ALPN "x-amzn-mqtt-ca" を付ける（8883 が塞がれた回線向け） */
    fun socketFactory(port: Int): SSLSocketFactory =
        if (port == 443) AlpnSocketFactory(context.socketFactory, arrayOf("x-amzn-mqtt-ca")) else context.socketFactory

    companion object {
        fun load(ctx: Context): AwsTls? {
            val a = ctx.assets
            val names = runCatching { a.list("aws")?.toSet() }.getOrNull() ?: return null
            val need = setOf("endpoint.txt", "client-id.txt", "AmazonRootCA1.pem", "device-cert.pem", "device-key.pk8")
            if (!names.containsAll(need)) return null

            val cf = CertificateFactory.getInstance("X.509")
            val ca = a.open("aws/AmazonRootCA1.pem").use { cf.generateCertificate(it) as X509Certificate }
            val cert = a.open("aws/device-cert.pem").use { cf.generateCertificate(it) as X509Certificate }
            val key = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(a.open("aws/device-key.pk8").use { it.readBytes() }))

            val pw = CharArray(0)
            val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setKeyEntry("device", key, pw, arrayOf(cert))
            }
            val trustStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setCertificateEntry("amazon-root-ca-1", ca)
            }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, pw) }
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trustStore) }
            val ssl = SSLContext.getInstance("TLSv1.2").apply { init(kmf.keyManagers, tmf.trustManagers, null) }

            return AwsTls(
                endpoint = a.open("aws/endpoint.txt").use { it.readBytes().decodeToString().trim() },
                clientId = a.open("aws/client-id.txt").use { it.readBytes().decodeToString().trim() },
                context = ssl,
            )
        }
    }
}

/** 生成するすべての SSLSocket に ALPN プロトコルを設定するラッパー */
private class AlpnSocketFactory(private val base: SSLSocketFactory, private val protocols: Array<String>) : SSLSocketFactory() {
    private fun Socket.alpn(): Socket = apply {
        (this as? SSLSocket)?.let { s -> s.sslParameters = s.sslParameters.apply { applicationProtocols = protocols } }
    }
    override fun getDefaultCipherSuites(): Array<String> = base.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = base.supportedCipherSuites
    override fun createSocket(): Socket = base.createSocket().alpn()
    override fun createSocket(s: Socket?, host: String?, port: Int, autoClose: Boolean): Socket = base.createSocket(s, host, port, autoClose).alpn()
    override fun createSocket(host: String?, port: Int): Socket = base.createSocket(host, port).alpn()
    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int): Socket = base.createSocket(host, port, localHost, localPort).alpn()
    override fun createSocket(host: InetAddress?, port: Int): Socket = base.createSocket(host, port).alpn()
    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int): Socket = base.createSocket(address, port, localAddress, localPort).alpn()
}
