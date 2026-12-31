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

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarFile;

import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.it.VerificationException;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression test for issue #582: restored generated sources must be re-registered as compile
 * and test-compile source roots so downstream mojos (such as {@code maven-source-plugin}) see
 * them on partial cache hits.
 */
@IntegrationTest("src/test/projects/issue-582-generated-source-roots")
class Issue582GeneratedSourceRootsTest {

    @Test
    void restoredGeneratedSourcesAreRegisteredAsSourceRoots(Verifier verifier)
            throws VerificationException, IOException {
        verifier.setAutoclean(false);

        // Build 1: clean test-compile populates cache with generated main, extra, and test sources.
        verifier.setLogFileName("../log-1.txt");
        verifier.executeGoals(Arrays.asList("clean", "test-compile"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("Saved Build to local file");

        // Build 2: clean package hits cached test-compile segment (PARTIAL_HIT) and runs
        // maven-source-plugin:jar-no-fork and test-jar-no-fork without re-running code generation.
        verifier.setLogFileName("../log-2.txt");
        verifier.executeGoals(Arrays.asList("clean", "package"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("Found cached build");
        verifier.verifyTextInLog("restored partially");
        verifier.verifyTextInLog("Skipping plugin execution (cached): antrun:run");
        verifier.verifyTextInLog("Skipping plugin execution (cached): build-helper:add-source");
        verifier.verifyTextInLog("Skipping plugin execution (cached): build-helper:add-test-source");
        verifyTextNotInLog(verifier, "Executing tasks");

        Path baseDir = Paths.get(verifier.getBasedir());
        Set<String> mainSourceEntries =
                jarEntries(baseDir.resolve("target/issue-582-generated-source-roots-0.0.1-SNAPSHOT-sources.jar"));
        assertTrue(mainSourceEntries.contains("com/example/App.java"), "Expected hand-written main source");
        assertTrue(
                mainSourceEntries.contains("com/example/GeneratedMain.java"),
                "Expected target/generated-sources/custom in sources jar; entries=" + mainSourceEntries);
        assertTrue(
                mainSourceEntries.contains("com/example/ExtraGenerated.java"),
                "Expected target/extra-gen-src in sources jar; entries=" + mainSourceEntries);
        assertFalse(
                mainSourceEntries.contains("custom/com/example/GeneratedMain.java"),
                "Must register exact sub-root rather than parent target/generated-sources");

        Set<String> testSourceEntries =
                jarEntries(baseDir.resolve("target/issue-582-generated-source-roots-0.0.1-SNAPSHOT-test-sources.jar"));
        assertTrue(testSourceEntries.contains("com/example/AppTest.java"), "Expected hand-written test source");
        assertTrue(
                testSourceEntries.contains("com/example/GeneratedTestHelper.java"),
                "Expected target/generated-test-sources/custom-test in test-sources jar; entries=" + testSourceEntries);

        // Build 3: clean verify (-X) hits the package cache entry re-saved by Build 2, confirming
        // re-registered source roots survive re-save and are restored again on cache hit.
        verifier.addCliOption("-X");
        verifier.setLogFileName("../log-3.txt");
        verifier.executeGoals(Arrays.asList("clean", "verify"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("Found cached build");
        verifier.verifyTextInLog("Restored compile source root:");
        verifier.verifyTextInLog("Restored test-compile source root:");
        verifier.verifyFilePresent("target/generated-sources/custom/com/example/GeneratedMain.java");
        verifier.verifyFilePresent("target/extra-gen-src/com/example/ExtraGenerated.java");
        verifier.verifyFilePresent("target/generated-test-sources/custom-test/com/example/GeneratedTestHelper.java");

        // Build 4: clean verify (-X) with restoreGeneratedSources=false must neither restore files
        // nor re-register missing generated source roots.
        verifier.addCliOption("-Dmaven.build.cache.restoreGeneratedSources=false");
        verifier.setLogFileName("../log-4.txt");
        verifier.executeGoals(Arrays.asList("clean", "verify"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("Found cached build");
        verifier.verifyFileNotPresent("target/generated-sources/custom/com/example/GeneratedMain.java");
        verifyTextNotInLog(verifier, "Restored compile source root:");
        verifyTextNotInLog(verifier, "Restored test-compile source root:");
    }

    private static void verifyTextNotInLog(Verifier verifier, String text) throws VerificationException {
        List<String> lines = verifier.loadFile(verifier.getBasedir(), verifier.getLogFileName(), false);
        for (String line : lines) {
            if (Verifier.stripAnsi(line).contains(text)) {
                throw new VerificationException("Unexpected text found in log: " + text);
            }
        }
    }

    private static Set<String> jarEntries(Path jarPath) throws IOException {
        Set<String> entries = new HashSet<>();
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            jar.stream().forEach(entry -> entries.add(entry.getName()));
        }
        return entries;
    }
}
