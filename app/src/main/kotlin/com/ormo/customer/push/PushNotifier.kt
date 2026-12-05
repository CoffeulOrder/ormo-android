package com.ormo.customer.push

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.ormo.customer.MainActivity
import com.ormo.customer.R
import com.ormo.domain.orders.PushMessage

/**
 * 주문 푸시를 시스템 알림으로 띄운다 (4.5.2). 제목·본문은 [com.ormo.domain.orders.PushRules] 가 만든 그대로 쓴다 — 제목에 앱 이름은 없다.
 * 알림을 누르면 주문 상세로 간다 ([EXTRA_ORDER_ID] → `AppNav`).
 */
object PushNotifier {
    const val CHANNEL_ID = "order_status"
    const val EXTRA_ORDER_ID = "ormo.orderId"

    /** 상태 표시줄 아이콘 배경색 (브랜드 파랑) */
    private const val BRAND = 0xFF298DFF.toInt()

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "주문 알림", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "음료 준비, 주문 거절·취소, 환불 소식을 알려드려요"
            },
        )
    }

    /** @return 알림을 띄웠는가 (OS 알림이 꺼져 있으면 false) */
    @SuppressLint("MissingPermission") // areNotificationsEnabled() 로 권한까지 확인한다
    fun show(context: Context, message: PushMessage): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        ensureChannel(context)
        val orderId = message.link.orderId
        val id = "$orderId:${message.type.name}".hashCode()
        val open = Intent(context, MainActivity::class.java).apply {
            // 같은 주문의 알림끼리만 같은 PendingIntent 가 되도록 data 로 구분한다 (extras 는 구분 기준이 아니다)
            data = Uri.parse("ormo://order/$orderId")
            putExtra(EXTRA_ORDER_ID, orderId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ormo)
            .setColor(BRAND)
            .setContentTitle(message.title)
            .setContentText(message.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.body))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        manager.notify(orderId, id, notification)
        return true
    }
}
