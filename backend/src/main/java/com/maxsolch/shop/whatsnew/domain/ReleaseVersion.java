package com.maxsolch.shop.whatsnew.domain;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A release number. Compared by {@link #order()}, not as text: v3.9.0 comes before v3.10.0. */
public record ReleaseVersion(int major, int minor, int patch) {

    /** A pre-release tag (v3.87.0-rc1) counts as its release. */
    private static final Pattern TAG = Pattern.compile("v?(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})(?:-[0-9A-Za-z.]+)?");
    private static final long STEP = 10_000;

    /** Empty for anything that is not a release tag ({@code latest}, a branch name, null). */
    public static Optional<ReleaseVersion> parse(String tag) {
        Matcher m = TAG.matcher(tag == null ? "" : tag.trim());
        return m.matches()
                ? Optional.of(new ReleaseVersion(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))))
                : Optional.empty();
    }

    public long order() {
        return (major * STEP + minor) * STEP + patch;
    }

    @Override
    public String toString() {
        return "v" + major + "." + minor + "." + patch;
    }
}
