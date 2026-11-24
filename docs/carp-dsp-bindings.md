# carp-dsp: bindings and output paths

When carp-dsp plans a run, it gives every input and output of every step a concrete [data location](https://github.com/carp-dk/carp.core-kotlin/blob/develop/docs/carp-analytics-data-locations.md).
Step-linked inputs get the location of the output they read, and outputs get a path in the run's workspace.
The executor then never has to work out how steps connect.

This is the job of `BindingsResolver` (`commonMain: application/plan/BindingsResolver.kt`).

## Where it fits

```mermaid
flowchart LR
    def["WorkflowDefinition"] --> sort["Topological sort<br/>(execution index)"]
    sort --> bind["BindingsResolver<br/>(per step, in order)"]
    bind --> compile["StepCompiler"]
    compile --> plan["ExecutionPlan"]
    plan --> run["Executor<br/>(anchors paths in the workspace)"]
```

`DefaultExecutionPlanner` sorts the steps first, so each step's position (its execution index) is known.
It then calls `BindingsResolver.resolve` once per step, in that order, so a producer's outputs are always resolved before the steps that read them:

```kotlin
fun resolve(
    step: Step,
    plannedSteps: Map<UUID, PlannedStep>,
    issues: MutableList<PlanIssue>,
    executionIndex: Int
): ResolvedBindings
```

The result, `ResolvedBindings`, holds a `ResolvedInput` and a `ResolvedOutput` per id, each with its location.
It is stored on the `PlannedStep`, and used by `ArgTokenExpander` and the executor.

## Outputs

Each output's location is placed in the workspace by `DataLocation.resolve( executionIndex, stepName, outputName )` (`commonMain: application/execution/workspace/DataLocationResolution.kt`).
Only file locations change:

| Output path | Result |
|---|---|
| Blank | `steps/{stepDir}/outputs/{outputName}.{extension}` |
| Relative, e.g. `results.csv` | `steps/{stepDir}/outputs/results.csv` |
| Absolute, e.g. `/data/out.csv` or `C:\data\out.csv` | Unchanged |
| Any other location type | Unchanged |

`{stepDir}` comes from `WorkspacePathFormatter.formatStepDirName`: the 1-based index, zero-padded to two digits, then the step name in lower snake case.
For example, the third step, "Extract Features", gets `03_extract_features`.
The workspace manager uses the same formatter, so paths in the plan match the folders created at run time.

## Inputs

An input without `stepRef` is external: its location is used as it is.
The resolver only warns, with `SYSTEM_SPECIFIC_PATH`, about file paths that will not work on another machine:

| Pattern | Example |
|---|---|
| Windows drive letter | `C:\Users\nigel\data.csv` |
| UNC network path | `\\server\share\file.edf` |
| User home directory | `/home/nigel/data.edf`, `/Users/nigel/data.edf` |

Whether the file exists is checked by the executor, not the planner.

An input with `stepRef` reads another step's output:

1. The producer is the planned step whose name is `stepRef`, or else whose step library id (`descriptorId`) is `stepRef`.
2. The output is the producer's output named by the input location's `outputId` metadata (set from the YAML `source.outputId`), or else the output with the input's own name.
3. The input gets that output's resolved location.

| Code | Severity | Cause |
|---|---|---|
| `MISSING_PRODUCER_STEP` | ERROR | No planned step matches `stepRef`. |
| `MISSING_PRODUCER_OUTPUT` | ERROR | The producer has no matching output. |

On either error the input keeps its own location, so the rest of the plan can still be built and every problem reported at once.

## Rules

- The resolver works in memory only: it never touches the file system.
- Paths in the plan are strings relative to the run's workspace. The executor anchors them to the workspace folder of the run.
- Every planned step gets `ResolvedBindings`, even when issues were found.
- Only outputs are placed in the workspace. External inputs are never moved or renamed.
