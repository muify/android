package com.muify.app.cloud

/**
 * Deployment-specific account defaults. The public build leaves this empty so the app never
 * hard-codes a private cloud host; the private cloud-archive overlay replaces [DEFAULT_BASE_URL]
 * with the deployment's server origin.
 */
object AccountDefaults {
    const val DEFAULT_BASE_URL: String = ""
}
