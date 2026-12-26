package com.aetherdeck.launcher;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.regex.Pattern;

import javax.crypto.Cipher;

/**
 * Minimal pure-Java ADB v1 client talking to local adbd (127.0.0.1:5555).
 * No Android framework imports so core crypto and protocol can be unit-tested on JVM.
 */
public final class LocalAdbClient {
    public static final int DEFAULT_PORT = 5555;
    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;

    private static final int A_VERSION = 0x01000000;
    private static final int A_MAXDATA = 256 * 1024;

    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_RSAPUBLICKEY = 3;

    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int AUTH_PROMPT_TIMEOUT_MS = 45000;

    static final int MODULUS_BYTES = 256;
    static final int ADB_PUBKEY_STRUCT_BYTES = 524;

    static final byte[] SHA1_ASN1_PREFIX = new byte[] {
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    private static final Pattern SAFE_PACKAGE_PATTERN = Pattern.compile("^[A-Za-z0-9._-]+$");

    public static final int ERR_NONE = 0;
    public static final int ERR_EMPTY_CMD = 1;
    public static final int ERR_BAD_PKG = 2;
    public static final int ERR_REJECTED = 3;
    public static final int ERR_AUTH_FAILED = 4;
    public static final int ERR_UNEXPECTED = 5;
    public static final int ERR_PROMPT_TIMEOUT = 6;
    public static final int ERR_UNAVAILABLE = 7;
    public static final int ERR_GENERIC = 8;

    private final File keyDir;
    private final String host;
    private final int port;
    private KeyPair cachedPair;

    public static final class Result {
        public final boolean ok;
        public final String output;
        public final boolean needsAuthHint;
        public final int errorCode;

        public Result(boolean ok, String output, boolean needsAuthHint) {
            this(ok, output, needsAuthHint, ok ? ERR_NONE : ERR_GENERIC);
        }

        public Result(boolean ok, String output, boolean needsAuthHint, int errorCode) {
            this.ok = ok;
            this.output = output;
            this.needsAuthHint = needsAuthHint;
            this.errorCode = errorCode;
        }
    }

    public static final class Packet {
        public final int command;
        public final int arg0;
        public final int arg1;
        public final byte[] payload;

        public Packet(int command, int arg0, int arg1, byte[] payload) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.payload = payload != null ? payload : new byte[0];
        }
    }

    public LocalAdbClient(File keyDir) {
        this(keyDir, "127.0.0.1", DEFAULT_PORT);
    }

    public LocalAdbClient(File keyDir, String host, int port) {
        this.keyDir = keyDir;
        this.host = host;
        this.port = port;
    }

    public static boolean isSafePackageName(String pkg) {
        return pkg != null && !pkg.isEmpty() && SAFE_PACKAGE_PATTERN.matcher(pkg).matches();
    }

    public Result runShell(String command) {
        if (command == null || command.trim().isEmpty()) {
            return new Result(false, "Empty command", false, ERR_EMPTY_CMD);
        }
        Socket socket = null;
        boolean sentPublicKey = false;
        try {
            KeyPair pair = getOrCreateKeyPair();
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            writePacket(out, A_CNXN, A_VERSION, A_MAXDATA, "host::\0".getBytes(StandardCharsets.UTF_8));

            boolean connected = false;
            boolean triedSignature = false;
            for (int step = 0; step < 6; step++) {
                Packet p = readPacket(in);
                if (p.command == A_CNXN) {
                    connected = true;
                    break;
                }
                if (p.command == A_AUTH && p.arg0 == AUTH_TOKEN) {
                    if (!triedSignature) {
                        triedSignature = true;
                        byte[] sig = signToken(pair.getPrivate(), p.payload);
                        writePacket(out, A_AUTH, AUTH_SIGNATURE, 0, sig);
                    } else if (!sentPublicKey) {
                        sentPublicKey = true;
                        byte[] pubPayload = encodeAdbPublicKeyPayload((RSAPublicKey) pair.getPublic(), "aetherdeck@tv");
                        writePacket(out, A_AUTH, AUTH_RSAPUBLICKEY, 0, pubPayload);
                        socket.setSoTimeout(AUTH_PROMPT_TIMEOUT_MS);
                    } else {
                        return new Result(false, "Debugging rejected by device", true, ERR_REJECTED);
                    }
                } else {
                    return new Result(false, Integer.toHexString(p.command), false, ERR_UNEXPECTED);
                }
            }

            if (!connected) {
                return new Result(false, "Could not authorize local debugging", sentPublicKey, ERR_AUTH_FAILED);
            }

            socket.setSoTimeout(READ_TIMEOUT_MS);
            final int localId = 1;
            int remoteId = 0;
            byte[] openData = ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8);
            writePacket(out, A_OPEN, localId, 0, openData);

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            while (true) {
                Packet p = readPacket(in);
                if (p.command == A_OKAY) {
                    if (remoteId == 0 && p.arg0 != 0) {
                        remoteId = p.arg0;
                    }
                } else if (p.command == A_WRTE) {
                    if (remoteId == 0 && p.arg0 != 0) {
                        remoteId = p.arg0;
                    }
                    if (p.payload.length > 0) {
                        output.write(p.payload);
                    }
                    if (remoteId != 0) {
                        writePacket(out, A_OKAY, localId, remoteId, null);
                    }
                } else if (p.command == A_CLSE) {
                    if (remoteId != 0) {
                        writePacket(out, A_CLSE, localId, remoteId, null);
                    }
                    break;
                }
            }

            return new Result(true, output.toString("UTF-8").trim(), false, ERR_NONE);
        } catch (IOException e) {
            if (sentPublicKey) {
                return new Result(false, "Approve the debugging prompt on the TV screen and try again", true, ERR_PROMPT_TIMEOUT);
            }
            return new Result(false, e.getMessage() != null ? e.getMessage() : "IO error", false, ERR_UNAVAILABLE);
        } catch (Exception e) {
            return new Result(false, e.getMessage() != null ? e.getMessage() : e.toString(), false, ERR_GENERIC);
        } finally {
            if (socket != null) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    public Result setPackageEnabled(String pkg, boolean enable) {
        if (!isSafePackageName(pkg)) {
            return new Result(false, "Invalid package name", false, ERR_BAD_PKG);
        }
        String cmd = enable
                ? "pm enable " + pkg
                : "pm disable-user --user 0 " + pkg + " && am force-stop " + pkg;
        return runShell(cmd);
    }

    public Result forceStop(String pkg) {
        if (!isSafePackageName(pkg)) {
            return new Result(false, "Invalid package name", false, ERR_BAD_PKG);
        }
        return runShell("am force-stop " + pkg);
    }

    public synchronized KeyPair getOrCreateKeyPair() throws Exception {
        if (cachedPair != null) return cachedPair;
        if (!keyDir.exists()) {
            keyDir.mkdirs();
        }
        File privFile = new File(keyDir, "adb_key.priv");
        File pubFile = new File(keyDir, "adb_key.pub");
        if (privFile.isFile() && pubFile.isFile()) {
            try {
                byte[] privBytes = readAll(privFile);
                byte[] pubBytes = readAll(pubFile);
                KeyFactory kf = KeyFactory.getInstance("RSA");
                PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(privBytes));
                PublicKey pub = kf.generatePublic(new X509EncodedKeySpec(pubBytes));
                cachedPair = new KeyPair(pub, priv);
                return cachedPair;
            } catch (Exception ignored) {
                // Regenerate corrupted key files
            }
        }
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair pair = kpg.generateKeyPair();
        writeAll(privFile, pair.getPrivate().getEncoded());
        writeAll(pubFile, pair.getPublic().getEncoded());
        cachedPair = pair;
        return pair;
    }

    public static byte[] encodeAdbPublicKeyStruct(RSAPublicKey pubKey) {
        BigInteger n = pubKey.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger r = BigInteger.ONE.shiftLeft(MODULUS_BYTES * 8);
        BigInteger rr = r.multiply(r).mod(n);
        int n0inv = r32.subtract(n.modInverse(r32)).mod(r32).intValue();

        ByteBuffer buf = ByteBuffer.allocate(ADB_PUBKEY_STRUCT_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(MODULUS_BYTES / 4); // 64 words
        buf.putInt(n0inv);
        buf.put(toLittleEndianFixed(n, MODULUS_BYTES));
        buf.put(toLittleEndianFixed(rr, MODULUS_BYTES));
        buf.putInt(pubKey.getPublicExponent().intValue());
        return buf.array();
    }

    public static byte[] encodeAdbPublicKeyPayload(RSAPublicKey pubKey, String comment) {
        byte[] struct = encodeAdbPublicKeyStruct(pubKey);
        String b64 = Base64.getEncoder().encodeToString(struct);
        String text = b64 + " " + comment + "\0";
        return text.getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] signToken(PrivateKey privateKey, byte[] token) throws Exception {
        byte[] digestInfo = new byte[SHA1_ASN1_PREFIX.length + token.length];
        System.arraycopy(SHA1_ASN1_PREFIX, 0, digestInfo, 0, SHA1_ASN1_PREFIX.length);
        System.arraycopy(token, 0, digestInfo, SHA1_ASN1_PREFIX.length, token.length);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, privateKey);
        return cipher.doFinal(digestInfo);
    }

    private static byte[] toLittleEndianFixed(BigInteger value, int len) {
        byte[] be = value.toByteArray();
        int srcPos = (be.length > 0 && be[0] == 0) ? 1 : 0;
        int srcLen = be.length - srcPos;
        if (srcLen > len) {
            throw new IllegalArgumentException("Integer too large for fixed width " + len + ": " + srcLen);
        }
        byte[] le = new byte[len];
        for (int i = 0; i < srcLen; i++) {
            le[i] = be[be.length - 1 - i];
        }
        return le;
    }

    public static void writePacket(OutputStream out, int command, int arg0, int arg1, byte[] payload) throws IOException {
        byte[] data = payload != null ? payload : new byte[0];
        int checksum = 0;
        for (byte b : data) {
            checksum += (b & 0xFF);
        }
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(command);
        header.putInt(arg0);
        header.putInt(arg1);
        header.putInt(data.length);
        header.putInt(checksum);
        header.putInt(command ^ 0xFFFFFFFF);
        out.write(header.array());
        if (data.length > 0) {
            out.write(data);
        }
        out.flush();
    }

    public static Packet readPacket(InputStream in) throws IOException {
        DataInputStream din = new DataInputStream(in);
        byte[] hdr = new byte[24];
        din.readFully(hdr);
        ByteBuffer buf = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN);
        int command = buf.getInt();
        int arg0 = buf.getInt();
        int arg1 = buf.getInt();
        int dataLen = buf.getInt();
        buf.getInt(); // checksum
        int magic = buf.getInt();
        if (magic != (command ^ 0xFFFFFFFF)) {
            throw new IOException("Invalid ADB packet magic");
        }
        if (dataLen < 0 || dataLen > A_MAXDATA) {
            throw new IOException("Invalid ADB payload length: " + dataLen);
        }
        byte[] payload = new byte[dataLen];
        if (dataLen > 0) {
            din.readFully(payload);
        }
        return new Packet(command, arg0, arg1, payload);
    }

    private static byte[] readAll(File file) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buf = new byte[1024];
            int n;
            while ((n = fis.read(buf)) >= 0) {
                baos.write(buf, 0, n);
            }
        }
        return baos.toByteArray();
    }

    private static void writeAll(File file, byte[] bytes) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(bytes);
        }
    }
}
