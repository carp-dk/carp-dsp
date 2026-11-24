package carp.dsp.core.application.authoring.validation


/**
 * Codes for the authoring and policy problems [WorkflowLinter] reports, on top of the structural
 * codes in [dk.cachet.carp.analytics.domain.validation.ValidationErrorCode].
 * Use [name] as [dk.cachet.carp.analytics.domain.validation.ValidationIssue.code].
 */
enum class LintCode
{
    // Authoring
    WORKFLOW_UNRESOLVED_STEP_REFERENCE,
    WORKFLOW_UNKNOWN_ENV_KIND,
    INVALID_UUID_FORMAT,

    // Reproducibility and provenance
    WORKFLOW_ENVIRONMENT_NOT_PINNED,
    EXTERNAL_DATA_UNATTRIBUTED,

    // Style, switched on by LinterConfiguration
    NAMING_CONVENTION_VIOLATION,
    DEPRECATED_VOCABULARY_DETECTED,
    MISSING_METADATA,
    UNUSED_ENVIRONMENT,
    WORKFLOW_TOO_LONG
}
