package com.terminal.elite.packages;

import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/** Pins tool identities supplied by the application independently of the signed catalog. */
public final class ToolTrust {
    private final Map<String, byte[]> certificates;

    public ToolTrust(Map<String, byte[]> certificates, Set<String> protectedPackages) {
        Map<String, byte[]> copy = new HashMap<>();
        for (Map.Entry<String, byte[]> identity : certificates.entrySet()) {
            String name = identity.getKey();
            byte[] pin = identity.getValue();
            if (!name.matches("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+") ||
                    protectedPackages.contains(name) || pin.length != 32) {
                throw new IllegalArgumentException("Invalid or protected tool identity");
            }
            copy.put(name, pin.clone());
        }
        this.certificates = Collections.unmodifiableMap(copy);
    }

    public void validate(SignedPackageIndex index) throws GeneralSecurityException {
        for (SignedPackageIndex.Entry entry : index.entries()) {
            requirePin(entry.name);
        }
    }

    /** Removal/planning needs the entire provisioned managed namespace. */
    public void requireCompleteIndex(SignedPackageIndex index) throws GeneralSecurityException {
        validate(index);
        if (index.entries().size() != certificates.size())
            throw new GeneralSecurityException("Catalog omits provisioned identities");
    }

    public byte[] certificateFor(SignedPackageIndex.Entry entry) throws GeneralSecurityException {
        return requirePin(entry.name).clone();
    }

    private byte[] requirePin(String name) throws GeneralSecurityException {
        byte[] pin = certificates.get(name);
        if (pin == null) throw new GeneralSecurityException("Tool identity is not provisioned");
        return pin;
    }
}
