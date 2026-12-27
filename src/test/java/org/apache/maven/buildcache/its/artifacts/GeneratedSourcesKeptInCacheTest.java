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

import java.util.Arrays;

import org.apache.maven.buildcache.its.CacheITUtils;
import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.it.VerificationException;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.Test;

/**
 * A build that does not restore the generated sources must not remove them from the cache entry.
 */
@IntegrationTest("src/test/projects/mbuildcache-115")
class GeneratedSourcesKeptInCacheTest {

    @Test
    void partialRestoreWithoutGeneratedSourcesKeepsThemInTheCache(Verifier verifier) throws VerificationException {
        verifier.setAutoclean(false);

        verifier.setLogFileName("../log-1.txt");
        verifier.executeGoals(Arrays.asList("clean", "compile"));
        verifier.verifyErrorFreeLog();
        verifier.verifyFilePresent("target/generated-sources/protobuf/Test.java");

        verifier.setLogFileName("../log-2.txt");
        verifier.addCliOption("-Dmaven.build.cache.restoreGeneratedSources=false");
        verifier.executeGoals(Arrays.asList("clean", "test"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog("restored partially");
        verifier.verifyFileNotPresent("target/generated-sources/protobuf/Test.java");

        verifier.setLogFileName("../log-3.txt");
        verifier.getCliOptions().clear();
        verifier.executeGoals(Arrays.asList("clean", "compile"));
        verifier.verifyErrorFreeLog();
        CacheITUtils.assertCacheHit(verifier);
        verifier.verifyFilePresent("target/generated-sources/protobuf/Test.java");
    }
}
