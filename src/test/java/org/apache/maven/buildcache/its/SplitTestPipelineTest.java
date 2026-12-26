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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import org.apache.maven.buildcache.its.junit.Inject;
import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.it.VerificationException;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.apache.maven.buildcache.its.CacheITUtils.CACHE_SAVED;
import static org.apache.maven.buildcache.its.CacheITUtils.assertNotInLog;

/**
 * A CI pipeline compiles once, then runs each test group on its own machine. The machines share nothing but the
 * remote cache: every build here starts with an empty local cache.
 */
@IntegrationTest("src/test/projects/split-tests")
class SplitTestPipelineTest {

    private static final String SKIPPED_COMPILE = "Skipping plugin execution (cached): compiler:compile";
    private static final String SKIPPED_TESTS = "Skipping plugin execution (cached): surefire:test";
    private static final String FIRST_GROUP_RUN = "Running org.apache.maven.caching.test.split.FirstGroupTest";
    private static final String SECOND_GROUP_RUN = "Running org.apache.maven.caching.test.split.SecondGroupTest";

    @Inject
    Verifier verifier;

    private Path workDirectory;
    private StrictDavServer remoteCache;
    private int buildCount;

    @BeforeEach
    void setUp() throws IOException {
        workDirectory = Paths.get(verifier.getBasedir()).toAbsolutePath().getParent();
        remoteCache = new StrictDavServer(Files.createDirectories(workDirectory.resolve("remote-cache")));
    }

    @AfterEach
    void tearDown() {
        remoteCache.close();
    }

    @Test
    void testGroupsReuseTheCompileStepAndARerunSkipsEverything() throws VerificationException {
        compile();
        verifier.verifyTextInLog(CACHE_SAVED);

        runTestGroup("first");
        verifier.verifyTextInLog(SKIPPED_COMPILE);
        verifier.verifyTextInLog(FIRST_GROUP_RUN);
        assertNotInLog(verifier, SECOND_GROUP_RUN);

        runTestGroup("second");
        verifier.verifyTextInLog(SKIPPED_COMPILE);
        verifier.verifyTextInLog(SECOND_GROUP_RUN);
        assertNotInLog(verifier, FIRST_GROUP_RUN);

        compile();
        verifier.verifyTextInLog(SKIPPED_COMPILE);
        assertNotInLog(verifier, CACHE_SAVED);

        for (String group : Arrays.asList("first", "second")) {
            runTestGroup(group);
            verifier.verifyTextInLog("from cache zone tests-" + group);
            verifier.verifyTextInLog(SKIPPED_COMPILE);
            verifier.verifyTextInLog(SKIPPED_TESTS);
            assertNotInLog(verifier, CACHE_SAVED);
        }
    }

    private void compile() throws VerificationException {
        build("test-compile", "compile", "compile");
    }

    private void runTestGroup(String group) throws VerificationException {
        build("verify", "tests-" + group + ",compile", "tests-" + group, "-Dgroups=" + group);
    }

    private void build(String phase, String inputZones, String outputZone, String... options)
            throws VerificationException {
        buildCount++;
        verifier.setAutoclean(false);
        verifier.getCliOptions().clear();
        for (String option : options) {
            verifier.addCliOption(option);
        }
        verifier.addCliOption("-Dmaven.build.cache.inputZones=" + inputZones);
        verifier.addCliOption("-Dmaven.build.cache.outputZone=" + outputZone);
        verifier.addCliOption("-Dmaven.build.cache.location=" + workDirectory.resolve("local-cache-" + buildCount));
        // Verifier#addCliOption would collapse the double slash of the URL
        verifier.setSystemProperty("maven.build.cache.remote.url", "http://localhost:" + remoteCache.getPort());
        verifier.addCliOption("-Dmaven.build.cache.remote.save.enabled=true");
        verifier.setLogFileName("../log-" + buildCount + ".txt");
        verifier.executeGoals(Arrays.asList("clean", phase));
        verifier.verifyErrorFreeLog();
    }
}
