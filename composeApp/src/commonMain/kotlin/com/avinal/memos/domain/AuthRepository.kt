package com.avinal.memos.domain

import com.avinal.memos.api.ApiResult
import com.avinal.memos.api.MemosApiClient
import com.avinal.memos.api.model.toDomain
import com.avinal.memos.util.TokenStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map

class AuthRepository(
    private val apiClient: MemosApiClient,
    private val tokenStore: TokenStore,
) {
    private val _currentUser = MutableStateFlow<User?>(null)
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    private val _serverVersion = MutableStateFlow<String?>(null)
    val serverVersion: StateFlow<String?> = _serverVersion.asStateFlow()

    private val _serverSupported = MutableStateFlow(true)
    val serverSupported: StateFlow<Boolean> = _serverSupported.asStateFlow()

    val isLoggedIn: Flow<Boolean> = tokenStore.accessToken.map { it != null }

    suspend fun login(serverUrl: String, token: String): ApiResult<User> {
        val tempClient = MemosApiClient(
            httpClient = com.avinal.memos.api.HttpClientFactory.create { token },
            baseUrlProvider = { serverUrl },
        )

        when (val profile = tempClient.getInstanceProfile()) {
            is ApiResult.Success -> {
                val version = profile.data.version
                _serverVersion.value = version
                // An empty version is unknown, not incompatible — don't block on it.
                _serverSupported.value = version.isBlank() || ServerVersion.isSupported(version)
                if (!_serverSupported.value) {
                    return ApiResult.Error(
                        426,
                        "Server $version is not supported. Nikki requires Memos ${ServerVersion.MIN_SUPPORTED} or newer — please upgrade your Memos instance.",
                    )
                }
            }
            else -> {}
        }

        return when (val result = tempClient.getMe()) {
            is ApiResult.Success -> {
                val user = result.data.toDomain()
                tokenStore.saveCredentials(serverUrl, token)
                _currentUser.value = user
                ApiResult.Success(user)
            }
            is ApiResult.Error -> result
            is ApiResult.NetworkError -> result
        }
    }

    suspend fun validateToken(): ApiResult<User> {
        when (val profile = apiClient.getInstanceProfile()) {
            is ApiResult.Success -> {
                _serverVersion.value = profile.data.version
                _serverSupported.value = profile.data.version.isBlank() ||
                    ServerVersion.isSupported(profile.data.version)
            }
            else -> {}
        }
        return when (val result = apiClient.getMe()) {
            is ApiResult.Success -> {
                val user = result.data.toDomain()
                _currentUser.value = user
                ApiResult.Success(user)
            }
            is ApiResult.Error -> {
                if (result.code == 401) logout()
                result
            }
            is ApiResult.NetworkError -> result
        }
    }

    suspend fun logout() {
        tokenStore.clear()
        _currentUser.value = null
        onLogout?.invoke()
    }

    var onLogout: (() -> Unit)? = null
}
