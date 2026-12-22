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
package org.apache.maven.buildcache.its.checksumcorrectness;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.apache.maven.buildcache.its.CacheITUtils;
import org.apache.maven.buildcache.its.MavenSetup;
import org.apache.maven.buildcache.its.ReferenceProjectBootstrap;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

/**
 * Verifies that a cache entry saved without {@code <attachedOutputs>} is not reused once they are configured, or once
 * saving them is enabled again: it does not contain them.
 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class AttachedOutputsChangeInvalidatesCacheTest {

    @BeforeAll
    static void setUpMaven() throws Exception {
        MavenSetup.configureMavenHome();
    }

    @Test
    void addedAttachedOutputInvalidatesCache() throws Exception {
        Verifier verifier = prepare("AddedAttachedOutput");

        cleanVerify(verifier, "../log-1.txt");
        verifier.verifyTextInLog(CacheITUtils.CACHE_SAVED);

        attachClasses(verifier);
        verifyMissThenHit(verifier);
    }

    @Test
    void enabledCacheCompileInvalidatesCache() throws Exception {
        Verifier verifier = prepare("EnabledCacheCompile");
        attachClasses(verifier);

        cleanVerify(verifier, "../log-1.txt", "-Dmaven.build.cache.cacheCompile=false");
        verifier.verifyTextInLog(CacheITUtils.CACHE_SAVED);

        verifyMissThenHit(verifier);
    }

    private static Verifier prepare(String qualifier) throws Exception {
        Path p01 = Paths.get("src/test/projects/reference-test-projects/p01-superpom-minimal")
                .toAbsolutePath();
        Verifier verifier = ReferenceProjectBootstrap.prepareProject(p01, qualifier);
        verifier.setAutoclean(false);
        return verifier;
    }

    private static void attachClasses(Verifier verifier) throws Exception {
        CacheITUtils.patchCacheConfig(verifier.getBasedir(), "</configuration>", """
                <attachedOutputs>
                    <dirNames>
                        <dirName>classes</dirName>
                    </dirNames>
                </attachedOutputs>
            </configuration>
            """);
    }

    private static void verifyMissThenHit(Verifier verifier) throws Exception {
        cleanVerify(verifier, "../log-2.txt");
        verifier.verifyTextInLog(CacheITUtils.CACHE_MISS);
        verifier.verifyTextInLog(CacheITUtils.CACHE_SAVED);

        cleanVerify(verifier, "../log-3.txt");
        verifier.verifyTextInLog(CacheITUtils.CACHE_HIT);
        verifier.verifyTextInLog("Skipping plugin execution (cached): compiler:compile");
        verifier.verifyFilePresent("target/classes/org/apache/maven/caching/test/p01/App.class");
    }

    private static void cleanVerify(Verifier verifier, String logFile, String... options) throws Exception {
        verifier.setLogFileName(logFile);
        List<String> args = new ArrayList<>(List.of("clean", "verify"));
        args.addAll(List.of(options));
        verifier.executeGoals(args);
        verifier.verifyErrorFreeLog();
    }
}
