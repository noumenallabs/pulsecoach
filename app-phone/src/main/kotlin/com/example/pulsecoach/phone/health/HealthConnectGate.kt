package com.example.pulsecoach.phone.health

/**
 * Spec 4.1.5 and spec 15: Health Connect is opt-in and least-privilege.
 *
 * Two rules are enforced here. Health Connect stays off until the user turns it
 * on, so nothing is read or written before consent. And a scope is only ever
 * usable if the app *asked* for it and the user *granted* it — a scope the app
 * never requested is not adopted just because the platform reports it, which is
 * what keeps a future permission addition from silently widening what the app
 * touches.
 */
class HealthConnectGate(
    private val requestedScopes: Set<String>,
) {
    var isEnabled: Boolean = false
        private set

    fun enable() {
        isEnabled = true
    }

    /** Spec 4.1.5: the user can turn it off again, and that withdraws everything. */
    fun disable() {
        isEnabled = false
    }

    /**
     * Spec 18.4: "Partial Health Connect permission grants only the granted
     * scopes." An ungranted scope is simply absent, so a feature that needs it
     * degrades rather than reading something it does not have.
     */
    fun grantedScopes(granted: Set<String>): Set<String> =
        if (!isEnabled) emptySet() else requestedScopes intersect granted
}
