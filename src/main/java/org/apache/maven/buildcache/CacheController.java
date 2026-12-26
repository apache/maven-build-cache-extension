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
package org.apache.maven.buildcache;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.apache.maven.buildcache.artifact.ArtifactRestorationReport;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.execution.MojoExecutionEvent;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.project.MavenProject;

/**
 * CacheController
 */
public interface CacheController {

    CacheResult findCachedBuild(
            MavenSession session, MavenProject project, List<MojoExecution> mojoExecutions, boolean skipCache);

    /**
     * Looks up what the output zone already holds for the build described by the given result.
     *
     * @param cacheResult    the result of {@link #findCachedBuild}
     * @param mojoExecutions the mojos scheduled for the build
     * @return the given result if it comes from the output zone, the lookup of the output zone otherwise
     */
    CacheResult findOutputZoneBuild(CacheResult cacheResult, List<MojoExecution> mojoExecutions);

    ArtifactRestorationReport restoreProjectArtifacts(CacheResult cacheResult);

    /**
     * Tells whether a cache entry can put back the compiled output a forked lifecycle would otherwise build
     * (typically {@code target/classes} and {@code target/test-classes}). A forked goal such as
     * {@code jetty:run} skips compilation on a cache hit, so if the entry only holds the final JAR the project
     * would be left with no classes. Callers use this to only restore a fork when the classes are actually there.
     *
     * @param cacheResult    the cache hit under consideration
     * @param project        the (forked) project being built
     * @param mojoExecutions the mojos scheduled for the forked lifecycle (used to see which phases it reaches)
     * @return true if the entry carries every compiled output directory the fork reaches
     */
    boolean canRestoreForkedOutputs(CacheResult cacheResult, MavenProject project, List<MojoExecution> mojoExecutions);

    /**
     * Tells whether a forked lifecycle may save its build. Entries are keyed by checksum alone, so a fork that
     * stopped early (e.g. {@code jetty:run} at {@code test-compile}) must not overwrite a fuller entry (e.g.
     * from {@code mvn install}). True only when nothing is cached yet, or the fork got further than the existing
     * entry.
     *
     * @param cacheResult    the lookup of the output zone (its build info is the existing entry, if any)
     * @param project        the (forked) project being built
     * @param mojoExecutions the mojos scheduled for the forked lifecycle
     * @return true if saving would not degrade an existing entry
     */
    boolean canSaveForkedBuild(CacheResult cacheResult, MavenProject project, List<MojoExecution> mojoExecutions);

    void save(
            CacheResult cacheResult,
            List<MojoExecution> mojoExecutions,
            Map<String, MojoExecutionEvent> executionEvents,
            Zone outputZone);

    boolean isForcedExecution(MavenProject project, MojoExecution execution);

    void saveCacheReport(MavenSession session);

    /**
     * Move pre-existing artifacts to staging directory to prevent caching stale files.
     * Called before mojos run to ensure save() only sees fresh files.
     *
     * @param session the Maven session
     * @param project the Maven project
     * @throws IOException if file operations fail
     */
    void stagePreExistingArtifacts(MavenSession session, MavenProject project) throws IOException;

    /**
     * Restore staged artifacts after save() completes.
     * Files that were rebuilt are discarded; files that weren't rebuilt are restored.
     *
     * @param session the Maven session
     * @param project the Maven project
     */
    void restoreStagedArtifacts(MavenSession session, MavenProject project);
}
