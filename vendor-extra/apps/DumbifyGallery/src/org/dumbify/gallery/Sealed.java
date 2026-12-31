package org.dumbify.gallery;

import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * An encrypted file that can be read from any place in it, so that a long video plays without being decrypted onto the storage.
 *
 * AES-256-GCM. Each file has its own random key, kept at its start, itself encrypted with the vault's key and tied to the file's name.
 * What follows is pieces of 256 kB, each sealed with its number and whether it is the last, so none can be changed, swapped or cut off
 * without the reading failing.
 */
final class Sealed implements Closeable {
    static final int PIECE = 256 * 1024, TAG = 16;
    private static final byte[] SIGN = "DUMBIFY1".getBytes(StandardCharsets.US_ASCII);
    private static final int HEAD = SIGN.length + 12 + 32 + TAG;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RandomAccessFile file;
    private final SecretKey key;
    private final long pieces;
    final long length;
    private byte[] piece;
    private long at = -1;

    Sealed(File f, String name, SecretKey vault) throws IOException, GeneralSecurityException {
        file = new RandomAccessFile(f, "r");
        try {
            byte[] sign = new byte[SIGN.length], own = new byte[HEAD - SIGN.length];
            file.readFully(sign);
            if (!Arrays.equals(sign, SIGN)) throw new IOException("not one of ours");
            file.readFully(own);
            key = new SecretKeySpec(open(vault, own, name), "AES");
            long body = file.length() - HEAD;
            pieces = (body + PIECE + TAG - 1) / (PIECE + TAG);
            length = body - pieces * TAG;
            if (pieces < 1 || length < 0) throw new EOFException();
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            file.close();
            throw e;
        }
    }

    /** @return how much was there to read, 0 at the end */
    synchronized int read(long from, byte[] to, int start, int size) throws IOException, GeneralSecurityException {
        int done = 0;
        while (done < size && from + done < length) {
            long n = (from + done) / PIECE;
            if (n != at) {
                byte[] b = new byte[(int) Math.min(PIECE + TAG, file.length() - HEAD - n * (PIECE + TAG))];
                file.seek(HEAD + n * (PIECE + TAG));
                file.readFully(b);
                piece = cipher(Cipher.DECRYPT_MODE, key, number(n, n == pieces - 1)).doFinal(b);
                at = n;
            }
            int in = (int) ((from + done) % PIECE), some = Math.min(size - done, piece.length - in);
            System.arraycopy(piece, in, to, start + done, some);
            done += some;
        }
        return done;
    }

    /** All of it, piece by piece. @return its fingerprint */
    byte[] copy(java.io.OutputStream to) throws IOException, GeneralSecurityException {
        MessageDigest sum = MessageDigest.getInstance("SHA-256");
        byte[] b = new byte[PIECE];
        long from = 0;
        for (int n; (n = read(from, b, 0, b.length)) > 0; from += n) {
            sum.update(b, 0, n);
            if (to != null) to.write(b, 0, n);
        }
        return sum.digest();
    }

    @Override public void close() throws IOException { file.close(); }

    /** @return the fingerprint of what went in */
    static byte[] write(InputStream in, File f, String name, SecretKey vault) throws IOException, GeneralSecurityException {
        byte[] own = new byte[32];
        RANDOM.nextBytes(own);
        SecretKey key = new SecretKeySpec(own, "AES");
        MessageDigest sum = MessageDigest.getInstance("SHA-256");
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(SIGN);
            out.write(seal(vault, own, name));
            byte[] now = in.readNBytes(PIECE), next;
            for (long n = 0; ; n++, now = next) {
                next = in.readNBytes(PIECE);
                sum.update(now);
                out.write(cipher(Cipher.ENCRYPT_MODE, key, number(n, next.length == 0)).doFinal(now));
                if (next.length == 0) break;
            }
            out.getFD().sync();
        }
        return sum.digest();
    }

    /** Something small: 12 random bytes, then the sealed rest. @param name ties it to its place */
    static byte[] seal(SecretKey k, byte[] plain, String name) throws GeneralSecurityException {
        byte[] n = new byte[12];
        RANDOM.nextBytes(n);
        Cipher c = cipher(Cipher.ENCRYPT_MODE, k, n);
        c.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        byte[] sealed = c.doFinal(plain);
        return ByteBuffer.allocate(12 + sealed.length).put(n).put(sealed).array();
    }

    static byte[] open(SecretKey k, byte[] sealed, String name) throws GeneralSecurityException {
        if (sealed.length < 12 + TAG) throw new GeneralSecurityException("too short");
        Cipher c = cipher(Cipher.DECRYPT_MODE, k, Arrays.copyOf(sealed, 12));
        c.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        return c.doFinal(sealed, 12, sealed.length - 12);
    }

    private static byte[] number(long n, boolean last) { return ByteBuffer.allocate(12).putInt(last ? 1 : 0).putLong(n).array(); }

    private static Cipher cipher(int way, SecretKey k, byte[] nonce) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(way, k, new GCMParameterSpec(TAG * 8, nonce));
        return c;
    }
}
