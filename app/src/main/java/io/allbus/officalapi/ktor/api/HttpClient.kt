package io.allbus.officalapi.ktor.api

import io.allbus.BuildConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.android.Android
import io.ktor.client.engine.cio.CIO
import io.ktor.client.engine.cio.endpoint
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.plugins.logging.SIMPLE
import io.ktor.serialization.gson.gson
import io.ktor.serialization.kotlinx.json.json

val httpClient = HttpClient(OkHttp) {
    engine {
        // this: OkHttpConfig
        config {
            // this: OkHttpClient.Builder
            followRedirects(true)
            retryOnConnectionFailure(true)
        }
    }
    install(Logging) {
        if (BuildConfig.DEBUG) {
            level = LogLevel.ALL
            logger = Logger.SIMPLE
        }
    }
    install(ContentNegotiation) {
        json()
    }
}

val okHttpClient = HttpClient(OkHttp) {
    engine {
        // this: OkHttpConfig
        config {
            // this: OkHttpClient.Builder
            followRedirects(true)
            retryOnConnectionFailure(true)
        }
    }
    install(Logging) {
        if (BuildConfig.DEBUG) {
            level = LogLevel.ALL
            logger = Logger.SIMPLE
        }
    }
    install(ContentNegotiation) {
        gson()
    }
}

val cioHttpClient = HttpClient(CIO){
    engine {
        // this: CIOEngineConfig
        maxConnectionsCount = 1000
        endpoint {
            // this: EndpointConfig
            maxConnectionsPerRoute = 100
            pipelineMaxSize = 20
            keepAliveTime = 5000
            connectTimeout = 5000
            connectAttempts = 5
        }

    }
    install(Logging) {
        if (BuildConfig.DEBUG) {
            level = LogLevel.ALL
            logger = Logger.SIMPLE
        }
    }
    install(ContentNegotiation) {
        json()
    }
}

val androidHttpClient = HttpClient(Android){
    engine {
        requestConfig = {

        }
    }
    install(Logging) {
        if (BuildConfig.DEBUG) {
            level = LogLevel.ALL
            logger = Logger.SIMPLE
        }
    }
    install(ContentNegotiation) {
        json()
    }
}

val client = ApiService.instance

//val newsClient = ApiService.newsInstance



