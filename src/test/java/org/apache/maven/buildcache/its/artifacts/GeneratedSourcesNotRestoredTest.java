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
package org.apache.maven.buildcache.its.artifacts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.maven.buildcache.its.CacheITUtils;
import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.buildcache.its.junit.IntegrationTestExtension;
import org.apache.maven.it.VerificationException;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A module saved again without restoring its generated sources must still have them in the new entry.
 */
@IntegrationTest("src/test/projects/generated-sources-not-restored")
class GeneratedSourcesNotRestoredTest {

    private static final String NOT_RESTORED = "-Dmaven.build.cache.restoreGeneratedSources=false";

    private static final Path BUILD_CACHE = Paths.get("target/build-cache/");

    @BeforeEach
    void clearCache() {
        IntegrationTestExtension.deleteDir(BUILD_CACHE);
    }

    @Test
    void packageAfterCompile(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);
        build(verifier, "1", "clean", "compile");

        build(verifier, "2", "clean", "package", NOT_RESTORED);
        verifier.verifyTextInLog("restored partially");
        verifier.verifyTextInLog(CacheITUtils.CACHE_SAVED);
        verifier.verifyFileNotPresent("target/generated-sources/early.txt");

        build(verifier, "3", "clean", "compile");
        verifier.verifyTextInLog("Skipping plugin execution (cached): antrun:run");
        verifier.verifyFilePresent("target/generated-sources/early.txt");
    }

    @Test
    void testAfterCompileWithoutOnDiskArtifacts(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);
        build(verifier, "1", "clean", "compile");

        build(verifier, "2", "clean", "test", NOT_RESTORED, "-Dmaven.build.cache.restoreOnDiskArtifacts=false");
        verifier.verifyTextInLog("restored partially");
        verifier.verifyTextInLog(CacheITUtils.CACHE_SAVED);

        build(verifier, "3", "clean", "compile", "-Dmaven.build.cache.restoreOnDiskArtifacts=false");
        verifier.verifyTextInLog("Skipping plugin execution (cached): antrun:run");
        verifier.verifyFilePresent("target/generated-sources/early.txt");
        verifier.verifyFilePresent("target/generated-test-sources/test.txt");
    }

    @Test
    void packageAfterTestCompile(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);
        build(verifier, "1", "clean", "test-compile");

        build(verifier, "2", "clean", "package", NOT_RESTORED);
        verifier.verifyTextInLog("restored partially");
        verifier.verifyTextInLog(CacheITUtils.CACHE_SAVED);
        verifier.verifyFileNotPresent("target/generated-test-sources/test.txt");

        build(verifier, "3", "clean", "test-compile");
        verifier.verifyTextInLog("Skipping plugin execution (cached): compiler:testCompile");
        verifier.verifyFilePresent("target/generated-test-sources/test.txt");
    }

    @Test
    void filesWrittenByTheBuildAreNotReplaced(Verifier verifier) throws VerificationException, IOException {
        verifier.setAutoclean(false);
        build(verifier, "1", "clean", "compile");

        build(verifier, "2", "clean", "verify", NOT_RESTORED);
        verifier.verifyTextInLog("restored partially");
        verifier.verifyTextInLog(CacheITUtils.CACHE_SAVED);

        build(verifier, "3", "clean", "compile");
        verifier.verifyFilePresent("target/generated-sources/late.txt");
        assertEquals(
                "new",
                Files.readString(Paths.get(verifier.getBasedir(), "target/generated-sources/changed.txt"))
                        .trim());
    }

    @Test
    void newEntryInRemoteCache(Verifier verifier) throws VerificationException, IOException {
        verifier.setAutoclean(false);
        useRemoteCache(verifier);
        build(verifier, "1", "clean", "compile");
        clearCache();

        build(verifier, "2", "clean", "test", NOT_RESTORED);
        verifier.verifyTextInLog("restored partially");
        clearLocalBuilds();

        // The zips of the new entry must be used here, not the ones of the first entry
        build(verifier, "3", "clean", "test");
        verifier.verifyTextInLog("Skipping plugin execution (cached): surefire:test");
        verifier.verifyFilePresent("target/generated-sources/early.txt");
        verifier.verifyFilePresent("target/generated-test-sources/test.txt");
        verifier.verifyFileNotPresent("target/generated-test-sources/early.txt");
    }

    @Test
    void newEntryInRemoteCacheAfterDownloadOfThePreviousOne(Verifier verifier)
            throws VerificationException, IOException {
        verifier.setAutoclean(false);
        useRemoteCache(verifier);
        build(verifier, "1", "clean", "test-compile");
        clearCache();
        build(verifier, "2", "clean", "test-compile");

        build(verifier, "3", "clean", "package", NOT_RESTORED);
        verifier.verifyTextInLog("restored partially");
        clearLocalBuilds();

        // Files downloaded by the second build are still there
        build(verifier, "4", "clean", "package");
        verifier.verifyTextInLog("Skipping plugin execution (cached): jar:jar");
        verifier.verifyFilePresent("target/generated-sources/early.txt");
        verifier.verifyFilePresent("target/generated-test-sources/test.txt");
        verifier.verifyFileNotPresent("target/generated-sources/test.txt");
    }

    @Test
    void savedEvenIfTheGeneratedSourcesAreMissing(Verifier verifier) throws VerificationException, IOException {
        verifier.setAutoclean(false);
        build(verifier, "1", "clean", "compile");
        List<Path> zips;
        try (Stream<Path> files = Files.walk(BUILD_CACHE)) {
            zips = files.filter(f -> f.getFileName().toString().contains("mvn-cache-ext-generated-source-"))
                    .collect(Collectors.toList());
        }
        assertEquals(1, zips.size());
        Files.delete(zips.get(0));

        build(verifier, "2", "clean", "package", NOT_RESTORED);
        verifier.verifyTextInLog("in the new cache entry");
        verifier.verifyTextInLog(CacheITUtils.CACHE_SAVED);

        build(verifier, "3", "clean", "package", NOT_RESTORED);
        verifier.verifyTextInLog("Skipping plugin execution (cached): jar:jar");
    }

    private static void useRemoteCache(Verifier verifier) throws IOException {
        // Not with addCliOption, which removes a slash from file:///
        Files.write(
                Paths.get(verifier.getBasedir(), ".mvn/maven.config"),
                Arrays.asList(
                        "-Dmaven.build.cache.remote.enabled=true",
                        "-Dmaven.build.cache.remote.save.enabled=true",
                        "-Dmaven.build.cache.remote.server.id=remote",
                        "-Dmaven.build.cache.remote.url="
                                + Paths.get(verifier.getBasedir())
                                        .resolveSibling("remote")
                                        .toUri()));
    }

    /** Removes the entries saved by this machine, but not the files downloaded from the remote cache. */
    private static void clearLocalBuilds() throws IOException {
        List<Path> dirs;
        try (Stream<Path> files = Files.walk(BUILD_CACHE)) {
            dirs = files.filter(f -> f.endsWith("local")).collect(Collectors.toList());
        }
        assertEquals(1, dirs.size());
        IntegrationTestExtension.deleteDir(dirs.get(0));
    }

    private static void build(Verifier verifier, String log, String... args) throws VerificationException {
        verifier.setLogFileName("../log-" + log + ".txt");
        verifier.executeGoals(Arrays.asList(args));
        verifier.verifyErrorFreeLog();
    }
}
