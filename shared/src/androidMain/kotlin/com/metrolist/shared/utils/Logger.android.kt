package com.metrolist.shared.utils

import timber.log.Timber

actual object Logger {
    actual fun d(
        tag: String,
        message: String,
    ) {
        Timber.tag(tag).d(message)
        AppLogStore.record(AppLogLevel.DEBUG, tag, message)
    }

    actual fun i(
        tag: String,
        message: String,
    ) {
        Timber.tag(tag).i(message)
        AppLogStore.record(AppLogLevel.INFO, tag, message)
    }

    actual fun w(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        Timber.tag(tag).w(throwable, message)
        AppLogStore.record(AppLogLevel.WARN, tag, message, throwable)
    }

    actual fun e(
        tag: String,
        message: String,
        throwable: Throwable?,
    ) {
        Timber.tag(tag).e(throwable, message)
        AppLogStore.record(AppLogLevel.ERROR, tag, message, throwable)
    }
}
