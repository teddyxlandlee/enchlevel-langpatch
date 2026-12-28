package xland.mcmod.enchlevellangpatch.impl;

import com.google.common.base.Preconditions;
import org.apiguardian.api.API;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.regex.Pattern;

@API(status = API.Status.INTERNAL)
@NotNullByDefault
public final class NamespacedKey {
    private static final Pattern NS_PATTERN, PATH_PATTERN;
    private final String canonicalString;

    public NamespacedKey(String namespace, String path) throws IllegalArgumentException {
        validate(namespace, path);
        this.canonicalString = namespace + ':' + path;
    }

    // Trusted implementation
    private NamespacedKey(String s) {
        this.canonicalString = s;
    }

    private static void validate(CharSequence namespace, CharSequence path) {
        Preconditions.checkArgument(NS_PATTERN.matcher(namespace).matches(), "Illegal namespace: %s", namespace);
        Preconditions.checkArgument(PATH_PATTERN.matcher(path).matches(), "Illegal path: %s", path);
    }

    public static NamespacedKey of(String s) throws IllegalArgumentException {
        final int i = s.indexOf(':');
        if (i < 0) return new NamespacedKey("minecraft", s);

        validate(s.substring(0, i), s.substring(i + 1));
        return new NamespacedKey(s);
    }

    @SuppressWarnings("unused")
    public String getNamespace() {
        int i = canonicalString.indexOf(':');
        return canonicalString.substring(0, i);
    }

    @SuppressWarnings("unused")
    public String getPath() {
        int i = canonicalString.indexOf(':');
        return canonicalString.substring(i + 1);
    }

    @Override
    public String toString() {
        return canonicalString;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        } else if (!(o instanceof NamespacedKey)) {
            return false;
        } else {
            NamespacedKey key = (NamespacedKey) o;
            return this.canonicalString.equals(key.canonicalString);
        }
    }

    @Override
    public int hashCode() {
        return canonicalString.hashCode();
    }

    static {
        NS_PATTERN = Pattern.compile("^[a-z0-9\\u002e\\u002d_]+$");
        PATH_PATTERN = Pattern.compile("^[a-z0-9\\u002e\\u002d_/]+$");
    }
}
