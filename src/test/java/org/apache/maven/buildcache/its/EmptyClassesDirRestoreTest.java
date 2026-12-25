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

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.buildcache.util.LogFileUtils;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.Test;

/**
 * A module whose target/classes is empty must still restore from cache.
 *
 * <p>The compiler sets that empty directory as the main artifact. It is saved as an empty zip, so that a missing
 * zip can only mean that the entry is broken.
 */
@IntegrationTest("src/test/projects/empty-classes-dir")
class EmptyClassesDirRestoreTest {

    private static final String SAVED = "Saved Build to local file: ";
    private static final String CANNOT_RESTORE = "Cannot restore project artifacts";

    @Test
    void restoresEmptyClassesDir(Verifier verifier) throws Exception {
        verifier.setAutoclean(false);

        verifier.setLogFileName("../log-1.txt");
        verifier.executeGoals(Arrays.asList("clean", "compile"));
        verifier.verifyErrorFreeLog();
        String savedLine = LogFileUtils.findFirstLineContainingTextsInLogs(verifier, SAVED);
        Path cachedZip = Paths.get(savedLine.substring(savedLine.indexOf(SAVED) + SAVED.length()))
                .resolveSibling("empty-classes-dir.jar");

        verifier.setLogFileName("../log-2.txt");
        verifier.executeGoals(Arrays.asList("clean", "compile"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog(
                "Found cached build, restoring org.apache.maven.caching.test:empty-classes-dir from cache");
        CacheITUtils.assertNotInLog(verifier, CANNOT_RESTORE);
        verifier.verifyFilePresent("target/classes");

        // The zip gets lost, for example because its upload failed: rebuild instead of restoring an empty directory
        Files.delete(cachedZip);
        verifier.setLogFileName("../log-3.txt");
        verifier.executeGoals(Arrays.asList("clean", "compile"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog(CANNOT_RESTORE);
    }
}
