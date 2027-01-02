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
package org.apache.maven.buildcache.its.failurerecovery;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.jar.JarFile;

import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.buildcache.util.LogFileUtils;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A cached file whose content changed since it was saved must not be restored. The module is built again instead.
 */
@IntegrationTest("src/test/projects/failure-recovery")
class DamagedCachedFileTest {

    private static final String SAVED = "Saved Build to local file: ";

    @Test
    void damagedCachedFileTriggersRebuild(Verifier verifier) throws Exception {
        verifier.setAutoclean(false);

        // compile caches a zip of target/classes, package caches the jar
        for (String phase : Arrays.asList("compile", "package")) {
            verifier.setLogFileName("../log-" + phase + "-1.txt");
            verifier.executeGoals(Arrays.asList("clean", phase));
            verifier.verifyErrorFreeLog();
            String savedLine = LogFileUtils.findFirstLineContainingTextsInLogs(verifier, SAVED);
            Path cachedFile = Paths.get(savedLine.substring(savedLine.indexOf(SAVED) + SAVED.length()))
                    .resolveSibling("failure-recovery.jar");

            Files.write(cachedFile, "damaged".getBytes(StandardCharsets.UTF_8));

            verifier.setLogFileName("../log-" + phase + "-2.txt");
            verifier.executeGoals(Arrays.asList("clean", phase));
            verifier.verifyErrorFreeLog();
            verifier.verifyTextInLog("Cached file is damaged and will not be used");
            verifier.verifyTextInLog("Cannot restore project artifacts, continuing with non cached build");
            verifier.verifyFilePresent("target/classes/org/apache/maven/buildcache/Hello.class");

            // The rebuild also replaces the damaged file in the cache
            try (JarFile jarFile = new JarFile(cachedFile.toFile())) {
                assertNotNull(jarFile.getEntry("org/apache/maven/buildcache/Hello.class"));
            }
        }
    }
}
