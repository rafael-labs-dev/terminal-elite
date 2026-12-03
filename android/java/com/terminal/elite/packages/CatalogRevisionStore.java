package com.terminal.elite.packages;

import android.content.Context;
import android.util.AtomicFile;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;

/** Single-process checkpoint kept in private, non-backed-up app storage. */
public final class CatalogRevisionStore {
    private final AtomicFile file;

    public CatalogRevisionStore(Context context) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), "elite-catalog-revision-v2"));
    }

    public SignedPackageIndex accept(byte[] index, byte[] signature, PublicKey trustedKey,
            long minimumRevision, long nowEpochSeconds) throws IOException, GeneralSecurityException {
        return accept(index, signature, trustedKey, minimumRevision, nowEpochSeconds, null);
    }

    public SignedPackageIndex accept(byte[] index, byte[] signature, PublicKey trustedKey,
            long minimumRevision, long nowEpochSeconds, ToolTrust trust)
            throws IOException, GeneralSecurityException {
        if (minimumRevision < 0) throw new GeneralSecurityException("Invalid revision floor");
        synchronized (CatalogRevisionStore.class) {
            byte[] acceptedDigest = new byte[32];
            long acceptedRevision = 0;
            DataInputStream state = readExisting();
            if (state != null) {
                try (DataInputStream input = state) {
                    acceptedRevision = input.readLong();
                    input.readFully(acceptedDigest);
                    if (acceptedRevision <= 0 || input.read() != -1)
                        throw new IOException("Invalid catalog checkpoint");
                }
            }
            if (index.length > 262144) throw new GeneralSecurityException("Catalog bounds exceeded");
            byte[] candidate = index.clone();
            SignedPackageIndex verified = SignedPackageIndex.verify(candidate, signature, trustedKey,
                Math.max(acceptedRevision, minimumRevision), nowEpochSeconds);
            if (trust != null) trust.validate(verified);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(candidate);
            if (verified.revision() == acceptedRevision) {
                if (!MessageDigest.isEqual(digest, acceptedDigest))
                    throw new GeneralSecurityException("Catalog revision already used by different contents");
            } else {
                write(verified.revision(), digest);
            }
            return verified;
        }
    }

    /** The persisted anti-rollback floor, without accepting new metadata. */
    public long minimumRevision() throws IOException {
        synchronized (CatalogRevisionStore.class) {
            DataInputStream state = readExisting();
            if (state == null) return 0;
            try (DataInputStream input = state) {
                long revision = input.readLong();
                byte[] digest = new byte[32];
                input.readFully(digest);
                if (revision <= 0 || input.read() != -1)
                    throw new IOException("Invalid catalog checkpoint");
                return revision;
            }
        }
    }

    private DataInputStream readExisting() throws IOException {
        try {
            return new DataInputStream(file.openRead());
        } catch (FileNotFoundException error) {
            File base = file.getBaseFile();
            if (base.exists() || new File(base.getPath() + ".bak").exists()) throw error;
            return null;
        }
    }

    private void write(long revision, byte[] digest) throws IOException {
        FileOutputStream stream = file.startWrite();
        try {
            DataOutputStream output = new DataOutputStream(stream);
            output.writeLong(revision);
            output.write(digest);
            stream.getFD().sync();
            file.finishWrite(stream);
        } catch (IOException | RuntimeException error) {
            file.failWrite(stream);
            throw error;
        }
        // AtomicFile logs some rename failures. Read back before accepting.
        try (DataInputStream input = new DataInputStream(file.openRead())) {
            byte[] saved = new byte[32];
            long savedRevision = input.readLong();
            input.readFully(saved);
            if (savedRevision != revision || !MessageDigest.isEqual(saved, digest) || input.read() != -1)
                throw new IOException("Catalog checkpoint was not committed");
        }
    }
}
