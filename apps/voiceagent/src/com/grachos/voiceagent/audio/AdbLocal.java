// SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
// SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
// Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
package com.grachos.voiceagent.audio;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;

/**
 * Cliente mínimo del protocolo ADB (el de «adb tcpip 5555», sin TLS) para que la app le pida al propio celular que
 * arranque el ayudante sin root, sin computadora. Solo hace lo necesario: conectar, autenticarse con una llave RSA
 * propia de la app (la primera vez el celular pregunta «¿Permitir depuración USB?» y hay que aceptar) y correr UN
 * comando de «shell:» leyendo su salida. Requiere que adbd escuche en TCP (5555): una vez tras cada reinicio,
 * `adb tcpip 5555` desde una computadora. Java puro: se prueba en la computadora contra un adbd falso.
 */
public final class AdbLocal {
    public static final int PUERTO = 5555;
    private static final int A_CNXN = 0x4e584e43, A_AUTH = 0x48545541, A_OPEN = 0x4e45504f, A_OKAY = 0x59414b4f,
            A_WRTE = 0x45545257, A_CLSE = 0x45534c43;
    private static final int VERSION = 0x01000001, MAX_DATOS = 256 * 1024;
    /** DigestInfo de SHA-1: adb firma el «token» de 20 bytes como si ya fuera un hash. */
    private static final byte[] PREFIJO_SHA1 = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private AdbLocal() {}

    /** Mensaje de ayuda cuando no hay nadie escuchando en 127.0.0.1:5555. */
    public static final String AYUDA_TCPIP = "adbd no escucha en el puerto 5555. Una vez tras cada reinicio del celular, desde una computadora: adb tcpip 5555";

    /**
     * Corre `shell:<comando>` y devuelve lo que imprimió. aviso: se llama si el celular está esperando que el dueño acepte la llave.
     * @throws IOException si no hay adbd en TCP, si el dueño no acepta a tiempo o si el protocolo falla.
     */
    public static String ejecutar(File archivoLlave, String host, int puerto, String comando, int esperaAceptarMs, ConexionAyudante.Diario diario) throws Exception {
        KeyPair llave = cargarOCrear(archivoLlave);
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, puerto), 3000);
            s.setSoTimeout(5000);
            DataInputStream in = new DataInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            enviar(out, A_CNXN, VERSION, MAX_DATOS, "host::\0".getBytes(StandardCharsets.US_ASCII));
            boolean firmado = false, conectado = false;
            while (!conectado) {
                Mensaje m = leer(in);
                if (m.cmd == A_CNXN) { conectado = true; }
                else if (m.cmd == A_AUTH && m.a0 == 1) {
                    if (!firmado) {
                        enviar(out, A_AUTH, 2, 0, firmar(llave.getPrivate(), m.datos));
                        firmado = true;
                    } else {
                        enviar(out, A_AUTH, 3, 0, clavePublicaParaAdb(llave));
                        if (diario != null) diario.log("ADB local: el celular debe mostrar «¿Permitir depuración USB?»; acéptalo (marca «siempre»).");
                        s.setSoTimeout(esperaAceptarMs);
                    }
                } else throw new IOException("ADB local: respuesta inesperada 0x" + Integer.toHexString(m.cmd));
            }
            s.setSoTimeout(15000);
            enviar(out, A_OPEN, 1, 0, ("shell:" + comando + "\0").getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            int remoto = 0;
            for (;;) {
                Mensaje m = leer(in);
                if (m.cmd == A_OKAY) remoto = m.a0;
                else if (m.cmd == A_WRTE) { salida.write(m.datos); enviar(out, A_OKAY, 1, m.a0, new byte[0]); }
                else if (m.cmd == A_CLSE) { return new String(salida.toByteArray(), StandardCharsets.UTF_8); }
                else throw new IOException("ADB local: mensaje inesperado 0x" + Integer.toHexString(m.cmd));
            }
        }
    }

    // ---- mensajes ----
    private static final class Mensaje { int cmd, a0, a1; byte[] datos; }

    private static void enviar(OutputStream out, int cmd, int a0, int a1, byte[] datos) throws IOException {
        int suma = 0;
        for (byte b : datos) suma += b & 0xff;
        ByteBuffer h = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(a0).putInt(a1).putInt(datos.length).putInt(suma).putInt(cmd ^ 0xffffffff);
        out.write(h.array());
        out.write(datos);
        out.flush();
    }

    private static Mensaje leer(DataInputStream in) throws IOException {
        byte[] h = new byte[24];
        in.readFully(h);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        Mensaje m = new Mensaje();
        m.cmd = b.getInt(); m.a0 = b.getInt(); m.a1 = b.getInt();
        int largo = b.getInt(); b.getInt();
        int magia = b.getInt();
        if (magia != (m.cmd ^ 0xffffffff) || largo < 0 || largo > MAX_DATOS) throw new IOException("ADB local: encabezado inválido");
        m.datos = new byte[largo];
        in.readFully(m.datos);
        return m;
    }

    // ---- llaves ----
    private static KeyPair cargarOCrear(File f) throws Exception {
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (f.isFile() && f.length() > 0) {
            PrivateKey pk = kf.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(new String(Files.readAllBytes(f.toPath()), StandardCharsets.US_ASCII).trim())));
            RSAPrivateCrtKey crt = (RSAPrivateCrtKey) pk;
            return new KeyPair(kf.generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent())), pk);
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        File tmp = new File(f.getPath() + ".nuevo");
        Files.write(tmp.toPath(), Base64.getEncoder().encode(kp.getPrivate().getEncoded()));
        if (!tmp.renameTo(f)) throw new IOException("ADB local: no pude guardar la llave");
        return kp;
    }

    static byte[] firmar(PrivateKey pk, byte[] token) throws Exception {
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(pk);
        s.update(PREFIJO_SHA1);
        s.update(token);
        return s.sign();
    }

    /** Llave pública en el formato de adb: base64(struct RSAPublicKey) + " nombre\0". */
    static byte[] clavePublicaParaAdb(KeyPair kp) {
        RSAPublicKey pub = (RSAPublicKey) kp.getPublic();
        String texto = Base64.getEncoder().encodeToString(estructuraAndroid(pub)) + " voiceagent@app\0";
        return texto.getBytes(StandardCharsets.US_ASCII);
    }

    /** struct { u32 palabras=64; u32 n0inv; u32 n[64]; u32 rr[64]; u32 e } en little-endian (n0inv = -n⁻¹ mod 2³², rr = (2²⁰⁴⁸)² mod n). */
    static byte[] estructuraAndroid(RSAPublicKey pub) {
        BigInteger n = pub.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        int n0inv = r32.subtract(n.modInverse(r32)).intValue();
        BigInteger rr = BigInteger.ONE.shiftLeft(4096).mod(n);
        ByteBuffer b = ByteBuffer.allocate(8 + 256 + 256 + 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(n0inv).put(aLittleEndian256(n)).put(aLittleEndian256(rr)).putInt(pub.getPublicExponent().intValue());
        return b.array();
    }

    private static byte[] aLittleEndian256(BigInteger x) {
        byte[] be = x.toByteArray(), le = new byte[256];
        for (int i = 0; i < be.length && i < 257; i++) { int j = be.length - 1 - i; if (i < 256) le[i] = be[j]; }
        return le;
    }
}
