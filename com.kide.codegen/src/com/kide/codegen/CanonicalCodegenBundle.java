package com.kide.codegen;

import java.util.List;
import java.util.Objects;

public record CanonicalCodegenBundle(
        String target,
        String targetVersion,
        String label,
        String generator,
        String modelFingerprint,
        String bundleFingerprint,
        List<GeneratedArtifact> artifacts) {
    public CanonicalCodegenBundle {
        target = Objects.requireNonNull(target, "target");
        targetVersion = Objects.requireNonNull(targetVersion, "targetVersion");
        label = Objects.requireNonNull(label, "label");
        generator = Objects.requireNonNull(generator, "generator");
        modelFingerprint = Objects.requireNonNull(modelFingerprint, "modelFingerprint");
        bundleFingerprint = Objects.requireNonNull(bundleFingerprint, "bundleFingerprint");
        artifacts = List.copyOf(Objects.requireNonNull(artifacts, "artifacts"));
    }
}
