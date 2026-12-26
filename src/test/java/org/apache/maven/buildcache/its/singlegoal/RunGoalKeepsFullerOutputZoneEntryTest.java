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
package org.apache.maven.buildcache.its.singlegoal;

import java.util.Arrays;

import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.it.VerificationException;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.Test;

import static org.apache.maven.buildcache.its.CacheITUtils.CACHE_SAVED;
import static org.apache.maven.buildcache.its.CacheITUtils.assertNotInLog;

/**
 * A run-style goal forks a build that stops at {@code test-compile}. It must not replace the entry of a full
 * {@code verify} in the output zone, even when it doesn't read that zone.
 */
@IntegrationTest("src/test/projects/single-goal-fork")
class RunGoalKeepsFullerOutputZoneEntryTest {

    @Test
    void forkDoesNotReplaceVerifyEntry(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);

        verifier.setLogFileName("../log-1.txt");
        verifier.setCliOptions(
                Arrays.asList("-Dmaven.build.cache.inputZones=full", "-Dmaven.build.cache.outputZone=full"));
        verifier.executeGoal("verify");
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog(CACHE_SAVED);

        verifier.setLogFileName("../log-2.txt");
        verifier.setCliOptions(
                Arrays.asList("-Dmaven.build.cache.inputZones=other", "-Dmaven.build.cache.outputZone=full"));
        verifier.executeGoal("dependency:analyze");
        verifier.verifyErrorFreeLog();
        assertNotInLog(verifier, CACHE_SAVED);
    }
}
