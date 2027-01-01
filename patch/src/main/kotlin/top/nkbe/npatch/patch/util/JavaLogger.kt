package top.nkbe.npatch.patch.util

class JavaLogger : Logger() {

    override fun d(msg: String) {
        if (verbose) println(msg)
    }

    override fun i(msg: String) {
        println(msg)
    }

    override fun e(msg: String) {
        System.err.println(msg)
    }
}
