package com.maxsolch.shop.platform.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Which release this process is. The image tag (v2.9.0) is the real one; the pom version is not bumped per release. */
@Component
public class RunningVersion {

    private final Environment env;
    private final ObjectProvider<BuildProperties> build;

    public RunningVersion(Environment env, ObjectProvider<BuildProperties> build) {
        this.env = env;
        this.build = build;
    }

    /** The image tag; empty when the backend was not started from a release image (a local run, tests). */
    public Optional<String> imageTag() {
        return Optional.ofNullable(env.getProperty("APP_VERSION")).filter(v -> !v.isBlank());
    }

    /** What to show a person: the image tag, else the pom version, else null. */
    public String label() {
        BuildProperties b = build.getIfAvailable();
        return imageTag().orElseGet(() -> b == null ? null : b.getVersion());
    }
}
