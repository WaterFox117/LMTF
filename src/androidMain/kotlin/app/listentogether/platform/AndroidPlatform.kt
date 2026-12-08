package app.listentogether.platform

import android.content.Context

/** 应用级 Context 的桥：expect/actual 的 object 没有构造参数，只能在这里拿 Context。 */
object AndroidApp {
    lateinit var context: Context
}
