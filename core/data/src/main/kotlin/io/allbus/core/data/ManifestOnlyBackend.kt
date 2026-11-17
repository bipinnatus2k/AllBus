package io.allbus.core.data

import io.allbus.core.backend.AbstractBackend
import io.allbus.core.backend.BackendManifest

/**
 * 只持有 manifest 的占位后端:用于协议/宿主 API 不兼容的插件,
 * 让 BackendRegistry/Negotiation 把它展示为 Disabled,而不是从列表消失。
 * 所有 op 走 AbstractBackend 的 Unsupported 默认实现。
 */
class ManifestOnlyBackend(manifest: BackendManifest) : AbstractBackend(manifest)