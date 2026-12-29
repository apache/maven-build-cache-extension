/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.buildcache.its;

import java.nio.file.Paths;
import java.util.Arrays;

import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.buildcache.its.junit.IntegrationTestExtension;
import org.apache.maven.it.VerificationException;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.apache.maven.buildcache.its.CacheITUtils.assertNotInLog;

/**
 * Reproducer for <a href="https://github.com/apache/maven-build-cache-extension/issues/593">Issue #593</a>:
 * reactor dependency resolution fails when an upstream module reaches the {@code package} phase with a
 * directory main artifact (such as {@code <packaging>quarkus</packaging>} fast-jar leaving
 * {@code target/classes} as the main artifact file) and is restored from the build cache.
 */
@IntegrationTest("src/test/projects/packaged-directory-artifact-restore")
class PackagedDirectoryArtifactReactorRestoreTest {

    private static final String UPSTREAM_RESTORED =
            "Found cached build, restoring org.apache.maven.caching.test.packageddir:packaged-dir-upstream from cache";

    @BeforeEach
    void clearCache() {
        IntegrationTestExtension.deleteDir(Paths.get("target/build-cache/"));
    }

    @Test
    void cleanVerifyTwiceResolvesCachedPackagedDirectoryModuleFromReactor(Verifier verifier)
            throws VerificationException {
        verifier.setAutoclean(false);

        verifier.setLogFileName("../log-verify-1.txt");
        verifier.executeGoals(Arrays.asList("clean", "verify"));
        verifier.verifyErrorFreeLog();
        assertNotInLog(verifier, UPSTREAM_RESTORED);

        verifier.setLogFileName("../log-verify-2.txt");
        verifier.executeGoals(Arrays.asList("clean", "verify"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog(UPSTREAM_RESTORED);
        verifier.verifyTextInLog("Skipping plugin execution (cached): resources:copy-resources");
        verifier.verifyFilePresent(
                "upstream/target/classes/org/apache/maven/caching/test/packageddir/upstream/Upstream.class");
        verifier.verifyFilePresent(
                "downstream/target/classes/org/apache/maven/caching/test/packageddir/downstream/Downstream.class");
    }

    @Test
    void cleanVerifyWithLazyRestoreResolvesCachedPackagedDirectoryModuleFromReactor(Verifier verifier)
            throws VerificationException {
        verifier.setAutoclean(false);

        verifier.setLogFileName("../log-lazy-1.txt");
        verifier.executeGoals(Arrays.asList("clean", "verify"));
        verifier.verifyErrorFreeLog();
        assertNotInLog(verifier, UPSTREAM_RESTORED);

        verifier.setLogFileName("../log-lazy-2.txt");
        verifier.addCliOption("-Dmaven.build.cache.lazyRestore=true");
        verifier.executeGoals(Arrays.asList("clean", "verify"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog(UPSTREAM_RESTORED);
        verifier.verifyTextInLog("Skipping plugin execution (cached): resources:copy-resources");
        verifier.verifyFilePresent(
                "upstream/target/classes/org/apache/maven/caching/test/packageddir/upstream/Upstream.class");
        verifier.verifyFilePresent(
                "downstream/target/classes/org/apache/maven/caching/test/packageddir/downstream/Downstream.class");
    }

    @Test
    void partialRestoreWithAttachedClassesKeepsTheMainArtifact(Verifier verifier) throws Exception {
        verifier.setAutoclean(false);
        CacheITUtils.writeFile(
                CacheITUtils.cacheConfigPath(verifier.getBasedir()),
                "<cache><configuration><attachedOutputs><dirNames><dirName>classes</dirName></dirNames>"
                        + "</attachedOutputs></configuration></cache>");

        // The second build replaces the compile entry, the third one restores the new entry
        for (String phase : Arrays.asList("compile", "verify", "verify")) {
            verifier.executeGoals(Arrays.asList("clean", phase));
            verifier.verifyErrorFreeLog();
        }
        verifier.verifyTextInLog("Skipping plugin execution (cached): resources:copy-resources");
    }

    @Test
    void emptyMainArtifactDirectoryResolvesFromReactor(Verifier verifier) throws Exception {
        verifier.setAutoclean(false);
        IntegrationTestExtension.deleteDir(Paths.get(verifier.getBasedir(), "upstream", "src", "main", "java"));
        IntegrationTestExtension.deleteDir(Paths.get(verifier.getBasedir(), "downstream", "src", "main", "java"));
        // The excluded resource only makes the resources plugin create an empty target/classes
        CacheITUtils.writeFile(
                Paths.get(verifier.getBasedir(), "upstream", "src", "main", "resources", "excluded.txt"), "excluded");
        CacheITUtils.replaceInFile(
                Paths.get(verifier.getBasedir(), "upstream", "pom.xml"),
                "<build>",
                "<build><resources><resource><directory>src/main/resources</directory>"
                        + "<excludes><exclude>**/*</exclude></excludes></resource></resources>");

        for (int i = 0; i < 2; i++) {
            verifier.executeGoals(Arrays.asList("clean", "verify"));
            verifier.verifyErrorFreeLog();
        }
        verifier.verifyTextInLog(UPSTREAM_RESTORED);
        assertNotInLog(verifier, "Cannot restore project artifacts");
    }
}
