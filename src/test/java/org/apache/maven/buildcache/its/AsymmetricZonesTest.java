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

import java.util.Arrays;

import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.it.VerificationException;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.Test;

import static org.apache.maven.buildcache.its.CacheITUtils.CACHE_SAVED;
import static org.apache.maven.buildcache.its.CacheITUtils.assertNotInLog;
import static org.apache.maven.buildcache.util.LogFileUtils.findLinesContainingTextsInLogs;
import static org.apache.maven.buildcache.xml.CacheConfigImpl.INPUT_ZONES;
import static org.apache.maven.buildcache.xml.CacheConfigImpl.OUTPUT_ZONE;
import static org.junit.jupiter.api.Assertions.assertEquals;

@IntegrationTest("src/test/projects/build-extension")
class AsymmetricZonesTest {

    private static final String PROJECT_NAME = "org.apache.maven.caching.test.simple:simple";
    private static final String ZONE_1 = "zone1";
    private static final String ZONE_2 = "zone2";

    @Test
    void simple(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);

        verifier.getCliOptions().clear();
        verifier.addCliOption("-D" + INPUT_ZONES + "=" + ZONE_1);
        verifier.addCliOption("-D" + OUTPUT_ZONE + "=" + ZONE_1);
        verifier.setLogFileName("../log-1.txt");
        verifier.executeGoal("verify");
        verifier.verifyErrorFreeLog();

        verifier.getCliOptions().clear();
        verifier.addCliOption("-D" + INPUT_ZONES + "=" + ZONE_2 + "," + ZONE_1);
        verifier.addCliOption("-D" + OUTPUT_ZONE + "=" + ZONE_2);
        verifier.setLogFileName("../log-2.txt");
        verifier.executeGoal("verify");
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("Found cached build, restoring " + PROJECT_NAME + " from cache zone " + ZONE_1);
        assertEquals(
                1,
                findLinesContainingTextsInLogs(verifier, "Project inputs calculated in")
                        .size());
        assertNotInLog(verifier, CACHE_SAVED);
    }

    @Test
    void fullyRestoredBuildLeavesNoEntryBreakingALongerBuild(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);

        verifier.getCliOptions().clear();
        verifier.addCliOption("-D" + INPUT_ZONES + "=ci");
        verifier.addCliOption("-D" + OUTPUT_ZONE + "=ci");
        verifier.setLogFileName("../log-1.txt");
        verifier.executeGoals(Arrays.asList("clean", "verify"));
        verifier.verifyErrorFreeLog();

        verifier.getCliOptions().clear();
        verifier.addCliOption("-D" + INPUT_ZONES + "=dev,ci");
        verifier.addCliOption("-D" + OUTPUT_ZONE + "=dev");
        verifier.setLogFileName("../log-2.txt");
        verifier.executeGoals(Arrays.asList("clean", "compile"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("Found cached build, restoring " + PROJECT_NAME + " from cache zone ci");

        verifier.getCliOptions().clear();
        verifier.addCliOption("-D" + INPUT_ZONES + "=dev");
        verifier.addCliOption("-D" + OUTPUT_ZONE + "=dev");
        verifier.setLogFileName("../log-3.txt");
        verifier.executeGoals(Arrays.asList("clean", "verify"));
        verifier.verifyErrorFreeLog();
    }

    @Test
    void fullHitWinsOverPartialHitOfAnEarlierZone(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);

        verifier.getCliOptions().clear();
        verifier.addCliOption("-D" + INPUT_ZONES + "=partial");
        verifier.addCliOption("-D" + OUTPUT_ZONE + "=partial");
        verifier.setLogFileName("../log-1.txt");
        verifier.executeGoal("compile");
        verifier.verifyErrorFreeLog();

        verifier.getCliOptions().clear();
        verifier.addCliOption("-D" + INPUT_ZONES + "=full");
        verifier.addCliOption("-D" + OUTPUT_ZONE + "=full");
        verifier.setLogFileName("../log-2.txt");
        verifier.executeGoal("verify");
        verifier.verifyErrorFreeLog();

        verifier.getCliOptions().clear();
        verifier.addCliOption("-D" + INPUT_ZONES + "=partial,full");
        verifier.addCliOption("-D" + OUTPUT_ZONE + "=full");
        verifier.setLogFileName("../log-3.txt");
        verifier.executeGoal("verify");
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("Found cached build, restoring " + PROJECT_NAME + " from cache zone full");
    }

    @Test
    void firstZoneWinsBetweenPartialHits(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);

        for (String zone : Arrays.asList("partial1", "partial2")) {
            verifier.getCliOptions().clear();
            verifier.addCliOption("-D" + INPUT_ZONES + "=" + zone);
            verifier.addCliOption("-D" + OUTPUT_ZONE + "=" + zone);
            verifier.setLogFileName("../log-" + zone + ".txt");
            verifier.executeGoal("compile");
            verifier.verifyErrorFreeLog();
        }

        verifier.getCliOptions().clear();
        verifier.addCliOption("-D" + INPUT_ZONES + "=partial2,partial1");
        verifier.addCliOption("-D" + OUTPUT_ZONE + "=partial2");
        verifier.setLogFileName("../log-partial.txt");
        verifier.executeGoal("verify");
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("Found cached build, restoring " + PROJECT_NAME + " from cache zone partial2");
    }
}
