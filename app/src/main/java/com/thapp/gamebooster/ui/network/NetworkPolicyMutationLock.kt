package com.thapp.gamebooster.ui.network

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex

@Singleton
class NetworkPolicyMutationLock @Inject constructor() {
    val mutex = Mutex()
}
