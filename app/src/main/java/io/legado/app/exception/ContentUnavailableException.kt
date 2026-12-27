package io.legado.app.exception

/**
 * 未取到可用的正文（空白 / 占位提示，如「正在转码中，请稍后再试」）。
 * 按取正文失败处理：不写缓存，由上层结束加载态并提示失败原因。
 */
class ContentUnavailableException(msg: String) : NoStackTraceException(msg)
