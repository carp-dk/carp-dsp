# carp-dsp: adding a task or environment type

The carp-dsp half of [adding a task or environment type](https://github.com/carp-dk/carp.core-kotlin/blob/develop/docs/carp-analytics-extending.md).
Start there: the type must first exist in core.

```mermaid
flowchart LR
    yaml[/"workflow.yaml"/] --> desc["Descriptor<br/>(carp-dsp authoring)"]
    desc -- "importer" --> def["WorkflowDefinition<br/>(core domain)"]
    def -- "StepCompiler<br/>EnvironmentRefResolver" --> plan["Execution plan<br/>(carp-dsp plan)"]
    plan -- "EnvironmentHandler" --> run["Run<br/>(carp-dsp runtime)"]
```

Paths below are relative to `carp.dsp.core/src/<sourceSet>/kotlin/carp/dsp/core/`.

## Adding a task type

Running example: a `JuliaTaskDefinition` that runs `julia <script> <args>`.

### 1. YAML

- [ ] Add `JuliaTaskDescriptor` with `@SerialName( "julia" )` to the sealed `TaskDescriptor` (`commonMain: application/authoring/descriptor/TaskDescriptor.kt`). The serial name is the YAML `type:`. Arguments stay strings, so `input.0` and `output.0` work.
- [ ] Map it to the domain type in `TaskImporter.importTask` (`jvmMain: application/authoring/mapper/TaskImporter.kt`). Derive the id with `DeterministicUUID.v5( workflowNamespace, "task:julia:<name>" )` and import arguments with `inferAndImportArgument`, like the other branches.
- [ ] Map it back in `WorkflowDescriptorExporter.exportTask` (`commonMain: application/authoring/mapper/WorkflowDescriptorExporter.kt`).

### 2. Planning

- [ ] Add a branch to `StepCompiler` (`commonMain: application/plan/StepCompiler.kt`) that returns `CommandSpec( executable = "julia", args = <script> + expanded args )`. Expand arguments with `argTokenExpander`, as `compileR` does.
- [ ] Update the "only ... are supported" message in the same file.

The environment decides how the command is run (for example inside Conda), so a new task type needs no runtime change.

### 3. Tests and docs

- [ ] `TaskImporterTest`, `WorkflowDescriptorExporterTest` and `StepCompilerTest`: the new branch, and a YAML to plan round trip.
- [ ] Add a row to the Tasks table in carp-dsp's `docs/WORKFLOW_REFERENCE.md`.
- [ ] If the type is built in, add an example workflow.

## Adding an environment type

Running example: a `VenvEnvironmentDefinition` for a Python virtualenv.

### 1. YAML

Environments in YAML have a `kind` and a flat `spec` map of string lists, so there is no descriptor class to add.

- [ ] Add a `"venv"` branch to `EnvironmentImporter` (`jvmMain: application/authoring/mapper/EnvironmentImporter.kt`) that reads the spec keys.
- [ ] Add the reverse in `resolveKindAndSpec` in `WorkflowDescriptorExporter` (`commonMain: application/authoring/mapper/WorkflowDescriptorExporter.kt`). Without it the kind is exported as `unknown`.
- [ ] List the kind in the KDoc of `EnvironmentDescriptor` (`commonMain: application/authoring/descriptor/WorkflowDescriptor.kt`).

### 2. Planning

- [ ] Add `VenvEnvironmentRef` to the sealed `EnvironmentRef` (`commonMain: application/plan/EnvironmentRef.kt`). It holds what the runtime needs, resolved from the definition.
- [ ] Map definition to ref in `EnvironmentRefResolver` (`commonMain: application/environment/EnvironmentRefResolver.kt`). Unmapped types resolve to `null` and cannot run.

### 3. Runtime

- [ ] Add `VenvEnvironmentHandler` (`jvmMain: infrastructure/execution/handlers/`) implementing `EnvironmentHandler`:
  - `canHandle`: true for `VenvEnvironmentRef`.
  - `setup`: create the environment and install dependencies; reuse an existing one through `EnvironmentStore`, as the Pixi and R handlers do.
  - `generateExecutionCommand`: wrap a command so it runs inside the environment.
  - `validate` and `teardown`.
- [ ] Register it in `EnvironmentHandlerRegistry` (`jvmMain: infrastructure/execution/EnvironmentHandlerRegistry.kt`).
- [ ] If it has a lock file, add it to `lockFilesOf` in `WorkflowExecutor` (`jvmMain: application/run/WorkflowExecutor.kt`), so the lock file is copied into the run bundle.

### 4. Tests and docs

- [ ] `EnvironmentImporterTest`, `WorkflowDescriptorExporterTest`, `EnvironmentRefResolverTest`, `EnvironmentHandlerRegistryTest` and a `VenvEnvironmentHandlerTest`.
- [ ] An integration test that runs a one-step workflow in the new environment, like `SingleStepPythonPixiTest`.
- [ ] Add a row to the Environments table in carp-dsp's `docs/WORKFLOW_REFERENCE.md`.
