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
import java.util.Collections;

import org.apache.maven.buildcache.its.junit.IntegrationTest;
import org.apache.maven.it.Verifier;
import org.junit.jupiter.api.Test;

import static org.apache.maven.buildcache.its.CacheITUtils.CACHE_HIT;
import static org.apache.maven.buildcache.its.CacheITUtils.CACHE_SAVED;
import static org.apache.maven.buildcache.xml.CacheConfigImpl.CACHE_LOCATION_PROPERTY_NAME;

/**
 * Reproducer for <a href="https://github.com/apache/maven-build-cache-extension/issues/592">Issue #592</a>:
 * reconciling a cached mojo that takes {@code MavenProject} through constructor injection fails with an
 * {@code OutOfScopeException}.
 */
@IntegrationTest("src/test/projects/mbuildcache-592")
class Issue592Test {

    @Test
    void restoresCachedMojoInjectingMavenProject(Verifier verifier) throws Exception {
        verifier.setAutoclean(false);
        verifier.setSystemProperty(
                CACHE_LOCATION_PROPERTY_NAME,
                Paths.get(verifier.getBasedir()).resolveSibling("cache").toString());

        verifier.setLogFileName("../log-1.txt");
        verifier.executeGoals(Collections.singletonList("verify"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog(CACHE_SAVED);

        verifier.setLogFileName("../log-2.txt");
        verifier.executeGoals(Collections.singletonList("verify"));
        verifier.verifyErrorFreeLog();
        verifier.verifyTextInLog(CACHE_HIT);
        verifier.verifyTextInLog("Skipping plugin execution (cached): dependency:unpack");
    }
}
