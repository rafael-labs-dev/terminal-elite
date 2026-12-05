package com.terminal.elite.engine;

import java.util.regex.Pattern;

/** Local, bounded recognition of explicit credential formats.
 * Arbitrary unlabeled passwords cannot be distinguished from ordinary words.
 * Never log, persist, transmit or modify the copied payload. */
final class ClipboardSensitivity {
    private ClipboardSensitivity() {}
    private static final Pattern CREDENTIAL = Pattern.compile(
        "(?i)(?:\\b(?:[a-z0-9]{1,64}[_-]){0,8}(?:password|passwd|passphrase|senha|secret|token|api[_-]?key|access[_-]?key|private[_-]?key|client[_-]?secret)\\b[\\\"']?[\\t ]{0,32}[:=][\\t ]{0,32}[\\\"']?[^\\s\\\"';,]+"
        + "|(?:^|\\s)--(?:password|passwd|passphrase|token|api-key|secret)(?:=|[\\t ]{1,32})[\\\"']?[^\\s\\\"';,]+"
        + "|\\bauthorization[\\t ]{0,32}:[\\t ]{0,32}(?:bearer|basic)[\\t ]{1,32}[^\\s\\\"';,]+"
        + "|\\b[a-z][a-z0-9+.-]{0,20}://[^\\s/@:]{1,256}:[^\\s/@]{1,256}@"
        + "|-----BEGIN (?:[A-Z0-9]+[ ]+){0,4}PRIVATE KEY-----"
        + "|\\b(?:gh[pousr]_[a-z0-9]{20,255}|github_pat_[a-z0-9_]{20,255}|xox[baprs]-[a-z0-9-]{12,255}|sk_(?:live|test)_[a-z0-9]{12,255}|eyJ[a-z0-9_-]{5,8192}+\\.[a-z0-9_-]{5,8192}+\\.[a-z0-9_-]{5,8192}+)\\b)");
    static boolean isSensitive(String text) {
        if(text==null || text.isEmpty())return false;
        if(text.length()>65536)return true;
        return CREDENTIAL.matcher(text).find();
    }
}
