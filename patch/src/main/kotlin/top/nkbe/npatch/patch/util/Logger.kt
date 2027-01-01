package top.nkbe.npatch.patch.util

abstract class Logger {

    var verbose: Boolean = false

    abstract fun d(msg: String)

    abstract fun i(msg: String)

    abstract fun e(msg: String)
}
