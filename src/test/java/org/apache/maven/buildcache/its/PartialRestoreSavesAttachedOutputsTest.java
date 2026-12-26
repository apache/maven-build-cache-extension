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

/**
 * When classes and test-classes are attached outputs, a partially restored build is saved, even if the generated
 * sources are not restored. Otherwise its tests would run again in every build.
 */
@IntegrationTest("src/test/projects/single-goal-fork")
class PartialRestoreSavesAttachedOutputsTest {

    @Test
    void secondTestBuildIsFullyRestored(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);
        verifier.addCliOption("-Dmaven.build.cache.restoreGeneratedSources=false");

        verifier.setLogFileName("../log-1.txt");
        verifier.executeGoals(Arrays.asList("clean", "compile"));
        verifier.verifyErrorFreeLog();

        verifier.setLogFileName("../log-2.txt");
        verifier.executeGoals(Arrays.asList("clean", "test"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("restored partially");

        verifier.setLogFileName("../log-3.txt");
        verifier.executeGoals(Arrays.asList("clean", "test"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("Skipping plugin execution (cached): surefire:test");
    }
}
