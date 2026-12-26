package com.aetherdeck.launcher;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;

import javax.crypto.Cipher;

public final class LocalAdbClientTest {
    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;

    public static void main(String[] args) throws Exception {
        File tmpDir = Files.createTempDirectory("aetherdeck_adb_test").toFile();
        try {
            LocalAdbClient client = new LocalAdbClient(tmpDir);
            KeyPair pair = client.getOrCreateKeyPair();
            RSAPublicKey pub = (RSAPublicKey) pair.getPublic();

            // 1. Validate 524-byte Android RSAPublicKey struct math
            byte[] struct = LocalAdbClient.encodeAdbPublicKeyStruct(pub);
            assertEq(struct.length, 524, "struct length must be 524");
            ByteBuffer bb = ByteBuffer.wrap(struct).order(ByteOrder.LITTLE_ENDIAN);
            int lenWords = bb.getInt();
            int n0inv = bb.getInt();
            byte[] nLe = new byte[256];
            byte[] rrLe = new byte[256];
            bb.get(nLe);
            bb.get(rrLe);
            int exp = bb.getInt();

            assertEq(lenWords, 64, "modulus_size_words must be 64");
            assertEq(exp, 65537, "exponent must be 65537");

            BigInteger n = pub.getModulus();
            BigInteger r32 = BigInteger.ONE.shiftLeft(32);
            BigInteger expectedN0Inv = r32.subtract(n.modInverse(r32)).mod(r32);
            assertEq(n0inv, expectedN0Inv.intValue(), "n0inv math mismatch");

            long check = (Integer.toUnsignedLong(n0inv) * n.mod(r32).longValue()) & 0xFFFFFFFFL;
            assertEq((int) ((check + 1L) & 0xFFFFFFFFL), 0, "n0inv inverse property failed");

            BigInteger decodedN = fromLittleEndian(nLe);
            if (!decodedN.equals(n)) {
                throw new AssertionError("Decoded modulus does not match public key modulus");
            }
            BigInteger expectedRR = BigInteger.ONE.shiftLeft(4096).mod(n);
            BigInteger decodedRR = fromLittleEndian(rrLe);
            if (!decodedRR.equals(expectedRR)) {
                throw new AssertionError("Decoded rr does not match (2^2048)^2 mod n");
            }

            // 2. Validate RSA PKCS1v15 DigestInfo(SHA-1, token) signature
            byte[] token = new byte[20];
            for (int i = 0; i < token.length; i++) token[i] = (byte) (i + 1);
            byte[] sig = LocalAdbClient.signToken(pair.getPrivate(), token);
            Cipher verify = Cipher.getInstance("RSA/ECB/PKCS1Padding");
            verify.init(Cipher.DECRYPT_MODE, pub);
            byte[] recovered = verify.doFinal(sig);
            byte[] expectedDigestInfo = new byte[LocalAdbClient.SHA1_ASN1_PREFIX.length + token.length];
            System.arraycopy(LocalAdbClient.SHA1_ASN1_PREFIX, 0, expectedDigestInfo, 0, LocalAdbClient.SHA1_ASN1_PREFIX.length);
            System.arraycopy(token, 0, expectedDigestInfo, LocalAdbClient.SHA1_ASN1_PREFIX.length, token.length);
            if (!Arrays.equals(recovered, expectedDigestInfo)) {
                throw new AssertionError("Signature verification mismatch");
            }

            // 3. Validate package sanitization
            if (!LocalAdbClient.isSafePackageName("com.aetherdeck.launcher")) {
                throw new AssertionError("Valid package rejected");
            }
            if (LocalAdbClient.isSafePackageName("com.bad;rm -rf /")) {
                throw new AssertionError("Unsafe package accepted");
            }

            // 4. End-to-end mock adbd server test
            final ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
            final int port = server.getLocalPort();
            final String[] serverError = new String[1];
            Thread mockThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    try (Socket s = server.accept()) {
                        InputStream in = s.getInputStream();
                        OutputStream out = s.getOutputStream();

                        LocalAdbClient.Packet cnxn = LocalAdbClient.readPacket(in);
                        assertEq(cnxn.command, A_CNXN, "expected A_CNXN");

                        LocalAdbClient.writePacket(out, A_AUTH, 1, 0, token);
                        LocalAdbClient.Packet authSig = LocalAdbClient.readPacket(in);
                        assertEq(authSig.command, A_AUTH, "expected A_AUTH");
                        assertEq(authSig.arg0, 2, "expected AUTH_SIGNATURE");
                        byte[] dec = verify.doFinal(authSig.payload);
                        if (!Arrays.equals(dec, expectedDigestInfo)) {
                            throw new AssertionError("mock adbd rejected signature");
                        }

                        LocalAdbClient.writePacket(out, A_CNXN, 0x01000000, 256 * 1024,
                                "device::mock".getBytes(StandardCharsets.UTF_8));

                        LocalAdbClient.Packet open = LocalAdbClient.readPacket(in);
                        assertEq(open.command, A_OPEN, "expected A_OPEN");
                        String openStr = new String(open.payload, StandardCharsets.UTF_8);
                        if (!openStr.startsWith("shell:echo ok")) {
                            throw new AssertionError("unexpected open payload: " + openStr);
                        }

                        int remoteId = 42;
                        LocalAdbClient.writePacket(out, A_OKAY, remoteId, open.arg0, null);
                        LocalAdbClient.writePacket(out, A_WRTE, remoteId, open.arg0,
                                "ok\n".getBytes(StandardCharsets.UTF_8));
                        LocalAdbClient.Packet ack = LocalAdbClient.readPacket(in);
                        assertEq(ack.command, A_OKAY, "expected A_OKAY ack");
                        LocalAdbClient.writePacket(out, A_CLSE, remoteId, open.arg0, null);
                    } catch (Throwable t) {
                        serverError[0] = t.toString();
                    } finally {
                        try {
                            server.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            });
            mockThread.start();

            LocalAdbClient mockClient = new LocalAdbClient(tmpDir, "127.0.0.1", port);
            LocalAdbClient.Result res = mockClient.runShell("echo ok");
            mockThread.join(5000);

            if (serverError[0] != null) {
                throw new AssertionError("Mock server error: " + serverError[0]);
            }
            if (!res.ok || !"ok".equals(res.output)) {
                throw new AssertionError("Unexpected shell result: ok=" + res.ok + " out=" + res.output);
            }

            System.out.println("PASS: LocalAdbClientTest (struct, n0inv/rr, RSA-SHA1 sig, sanitizer, mock adbd)");
        } finally {
            File[] files = tmpDir.listFiles();
            if (files != null) {
                for (File f : files) f.delete();
            }
            tmpDir.delete();
        }
    }

    private static BigInteger fromLittleEndian(byte[] le) {
        byte[] be = new byte[le.length + 1];
        for (int i = 0; i < le.length; i++) {
            be[le.length - i] = le[i];
        }
        return new BigInteger(be);
    }

    private static void assertEq(int actual, int expected, String msg) {
        if (actual != expected) {
            throw new AssertionError(msg + ": expected=" + expected + " actual=" + actual);
        }
    }
}
