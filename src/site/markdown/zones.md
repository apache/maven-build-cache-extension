<!---
 Licensed to the Apache Software Foundation (ASF) under one or more
 contributor license agreements.  See the NOTICE file distributed with
 this work for additional information regarding copyright ownership.
 The ASF licenses this file to You under the Apache License, Version 2.0
 (the "License"); you may not use this file except in compliance with
 the License.  You may obtain a copy of the License at

      http://www.apache.org/licenses/LICENSE-2.0

 Unless required by applicable law or agreed to in writing, software
 distributed under the License is distributed on an "AS IS" BASIS,
 WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 See the License for the specific language governing permissions and
 limitations under the License.
-->

## Overview

By default, the cache holds one result per project checksum: a build replaces what another build of the same sources
saved. Cache zones let several results coexist for one checksum. Use them when builds of the same sources do different
work, like CI jobs that each run a part of the tests.

A build reads from its input zones and saves to its output zone:

| Parameter                                    | Description                                              | Default        |
|----------------------------------------------|----------------------------------------------------------|----------------|
| `-Dmaven.build.cache.inputZones=<zone>,...`  | Comma separated list of zones to restore from, in order  | `default-zone` |
| `-Dmaven.build.cache.outputZone=<zone>`      | The only zone to save to                                 | `default-zone` |

* The first input zone holding a complete result for the requested build wins. Without any, the first one holding a
  partial result does, and the build runs what is missing.
* Only the winning zone is tried. For example, when `skipTests` is [reconciled](how-to.html) and the winning zone holds a
  build made with `-DskipTests`, a build that runs the tests refuses that result and rebuilds the project. It does not look
  for a result with tests in the other input zones.
* Nothing is saved when the whole build was restored, whichever zone it came from.
* A build only reads the zones it lists: add the output zone to the input zones to reuse its results.
* `maxBuildsCached` and `maven.build.cache.remote.save.final` apply to each zone separately.
* A zone name holds letters, digits, `_`, `-` and `.`, and cannot start with `.`.

Zones are created on first use. They can be set on the command line or in `.mvn/maven.config`, not in the POM.

## Split the tests between parallel CI jobs

A first job compiles, then each following job runs one group of tests on top of that compilation. The jobs only share a
[remote cache](remote-cache.html), which they must be allowed to write to.

**Compiled classes must be part of the cache.** Without `test-classes` below, the test jobs would skip the compilation,
find no test to run and succeed:

```xml
<configuration>
    <attachedOutputs>
        <dirNames>
            <dirName>classes</dirName>
            <dirName>test-classes</dirName>
        </dirNames>
    </attachedOutputs>
</configuration>
```

```shell
# First job
mvn clean test-compile -Dmaven.build.cache.inputZones=compile -Dmaven.build.cache.outputZone=compile

# Following jobs, in parallel
mvn clean verify -Dgroups=first -Dmaven.build.cache.inputZones=tests-first,compile -Dmaven.build.cache.outputZone=tests-first
mvn clean verify -Dgroups=second -Dmaven.build.cache.inputZones=tests-second,compile -Dmaven.build.cache.outputZone=tests-second
```

`-Dgroups` does not change the project checksum. In a single zone, the second group would be considered done as soon as
the first one is. With one zone per group, each job only skips its own tests, and running the pipeline again on the same
sources skips everything.

For the same reason, never read the zone of a test group from a build that must run all the tests.

## Reuse the CI compilation on developer machines

Developers can start from what the CI compiled, while running all the tests themselves. Make it the default in
`.mvn/maven.config`:

```
-Dmaven.build.cache.inputZones=dev,compile
-Dmaven.build.cache.outputZone=dev
```

`mvn verify` then downloads the compiled classes from the `compile` zone and runs the rest. The result goes to the `dev`
zone of the local cache, so the next run on the same sources is fully restored.

The CI jobs keep their own zones, since the command line takes precedence over `.mvn/maven.config`. As long as developer
machines do not enable `maven.build.cache.remote.save.enabled`, their results stay local.
