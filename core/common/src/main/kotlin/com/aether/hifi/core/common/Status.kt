package com.aether.hifi.core.common

/**
 * Honest status vocabulary for every feature shown in the UI.
 * The first five come from the project spec; [Planned] covers roadmap items not started yet.
 */
enum class FeatureStatus(val label: String) {
    Implemented("Implemented"),
    PartiallyImplemented("Partially implemented"),
    Experimental("Experimental"),
    NotSupported("Not supported"),
    PendingApiAccess("Pending API access"),
    Planned("Planned"),
}

/** Where a technical value came from. UI must never show a value without knowing this. */
enum class Provenance(val label: String) {
    Verified("Verified"),
    Reported("Reported"),
    NotAvailable("Not available"),
}
