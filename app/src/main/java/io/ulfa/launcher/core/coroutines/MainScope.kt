package io.ulfa.launcher.core.coroutines

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

internal fun mainSupervisorScope() = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
