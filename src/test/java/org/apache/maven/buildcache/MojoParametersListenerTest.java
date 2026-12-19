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

import java.util.Map;

import org.apache.maven.buildcache.xml.CacheState;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.execution.MojoExecutionEvent;
import org.apache.maven.model.Plugin;
import org.apache.maven.plugin.Mojo;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

class MojoParametersListenerTest {

    @Test
    void recordsExecutionsOnlyWhenInitializedAndRemovesByProjectIdentity() {
        MojoParametersListener listener = new MojoParametersListener();
        MavenProject project = createProject("com.example", "demo", "1.0");
        MavenProject forkedProject = createProject("com.example", "demo", "1.0");
        assertEquals(project, forkedProject);
        assertNotEquals(System.identityHashCode(project), System.identityHashCode(forkedProject));

        MojoExecution compile = createExecution("compile", "compile", "default-compile");
        MojoExecution forkedSite = createExecution("site", "site", "default-site");

        listener.beforeMojoExecution(createEvent(project, compile));
        assertNull(listener.getProjectExecutions(project));

        listener.setCacheState(CacheState.INITIALIZED);
        MojoExecutionEvent compileEvent = createEvent(project, compile);
        MojoExecutionEvent forkedEvent = createEvent(forkedProject, forkedSite);
        listener.beforeMojoExecution(compileEvent);
        listener.beforeMojoExecution(forkedEvent);

        Map<String, MojoExecutionEvent> recorded = listener.getProjectExecutions(project);
        assertEquals(1, recorded.size());
        assertSame(compileEvent, recorded.get(CacheUtils.mojoExecutionKey(compile)));

        Map<String, MojoExecutionEvent> forkedRecorded = listener.getProjectExecutions(forkedProject);
        assertEquals(1, forkedRecorded.size());
        assertSame(forkedEvent, forkedRecorded.get(CacheUtils.mojoExecutionKey(forkedSite)));

        // Removing the forked project instance must not drop the originating project's events.
        listener.removeProjectExecutions(forkedProject);
        assertNull(listener.getProjectExecutions(forkedProject));
        assertSame(recorded, listener.getProjectExecutions(project));

        listener.removeProjectExecutions(project);
        assertNull(listener.getProjectExecutions(project));

        listener.removeProjectExecutions(null);
        assertNull(listener.getProjectExecutions(null));
    }

    private static MavenProject createProject(String groupId, String artifactId, String version) {
        MavenProject project = new MavenProject();
        project.setGroupId(groupId);
        project.setArtifactId(artifactId);
        project.setVersion(version);
        return project;
    }

    private static MojoExecution createExecution(String goal, String phase, String executionId) {
        Plugin plugin = new Plugin();
        plugin.setGroupId("org.apache.maven.plugins");
        plugin.setArtifactId("maven-compiler-plugin");
        MojoExecution execution = new MojoExecution(plugin, goal, executionId);
        execution.setLifecyclePhase(phase);
        return execution;
    }

    private static MojoExecutionEvent createEvent(MavenProject project, MojoExecution execution) {
        return new MojoExecutionEvent(mock(MavenSession.class), project, execution, mock(Mojo.class));
    }
}
