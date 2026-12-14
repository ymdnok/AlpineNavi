package com.example.alpinenavi

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SessionInfo
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator

/**
 * Android Auto専用の入口。
 *
 * スマートフォン版 MainActivity とは独立した Car App セッションとして動作させ、
 * 今後、共通のナビ状態・Mapbox表示・AlpineNavi用レイアウトを段階的に接続する。
 */
class AlpineNaviCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(sessionInfo: SessionInfo): Session =
        AlpineNaviCarSession()
}

private class AlpineNaviCarSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen =
        AlpineNaviCarScreen(carContext)
}

private class AlpineNaviCarScreen(carContext: androidx.car.app.CarContext) : Screen(carContext) {
    override fun onGetTemplate(): Template =
        NavigationTemplate.Builder().build()
}
