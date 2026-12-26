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

/**
 * If target/classes was only restored and no other output is cached, the build must not replace the compile entry.
 */
@IntegrationTest("src/test/projects/checksum-correctness")
class PartialRestoreKeepsCompileEntryTest {

    @BeforeEach
    void clearCache() {
        IntegrationTestExtension.deleteDir(Paths.get("target/build-cache/"));
    }

    @Test
    void testClassesAreCompiledAgainAfterClean(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);
        build(verifier, "1", "clean", "compile");

        build(verifier, "2", "clean", "test-compile");
        verifier.verifyTextInLog("restored partially");

        // Without the test classes, this build would pass without running any test
        build(verifier, "3", "clean", "test");
        verifier.verifyFilePresent("target/test-classes/org/apache/maven/buildcache/HelloTest.class");
    }

    @Test
    void singleGoalKeepsTheEntryUsable(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);
        build(verifier, "1", "compile");

        build(verifier, "2", "surefire:test");
        verifier.verifyTextInLog("restored partially");

        build(verifier, "3", "compile");
        verifier.verifyTextInLog("Skipping plugin execution (cached): compiler:compile");
    }

    private static void build(Verifier verifier, String log, String... goals) throws VerificationException {
        verifier.setLogFileName("../log-" + log + ".txt");
        verifier.executeGoals(Arrays.asList(goals));
        verifier.verifyErrorFreeLog();
    }
}
