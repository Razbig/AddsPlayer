package com.razbig.addsplayer

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.CountDownTimer
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.widget.Button
import android.widget.TextView

class UpdateDialog(
    private val activity: Activity,
    private val installedVersion: String,
    private val newVersion: String,
    private val description: String?,
    private val isAutoCheck: Boolean,
    private val onUpdateClicked: () -> Unit,
    private val onLaterClicked: () -> Unit
) {

    companion object {
        private const val TAG = "UpdateDialog"
        private const val TIMER_SECONDS = 15
    }

    private var dialog: Dialog? = null
    private var countDownTimer: CountDownTimer? = null
    private var isTimerCancelled = false

    fun show() {
        if (activity.isFinishing || activity.isDestroyed) {
            Log.w(TAG, "Activity завершується або знищена, діалог не показується")
            return
        }

        val dialog = Dialog(activity)
        this.dialog = dialog

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(R.layout.dialog_update)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)

        val textCurrentVersion = dialog.findViewById<TextView>(R.id.text_current_version)
        val textNewVersion = dialog.findViewById<TextView>(R.id.text_new_version)
        val textDescription = dialog.findViewById<TextView>(R.id.text_update_description)
        val textTimer = dialog.findViewById<TextView>(R.id.text_timer)
        val btnUpdate = dialog.findViewById<Button>(R.id.btn_update)
        val btnLater = dialog.findViewById<Button>(R.id.btn_later)

        textCurrentVersion.text = "Поточна версія: $installedVersion"
        textNewVersion.text = "Нова версія: $newVersion"

        if (!description.isNullOrBlank()) {
            textDescription.text = description
            textDescription.visibility = View.VISIBLE
        } else {
            textDescription.visibility = View.GONE
        }

        btnUpdate.setOnClickListener {
            cancelTimer()
            btnUpdate.isEnabled = false
            btnLater.isEnabled = false
            btnUpdate.text = "Завантаження..."
            Log.d(TAG, "Користувач натиснув «Оновити»")
            onUpdateClicked()
        }

        btnLater.setOnClickListener {
            cancelTimer()
            Log.d(TAG, "Користувач натиснув «Пізніше»")
            dialog.dismiss()
            onLaterClicked()
        }

        val cancelTimerOnUserAction = View.OnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                cancelTimerOnUserInteraction()
            }
            false
        }

        dialog.window?.decorView?.setOnTouchListener(cancelTimerOnUserAction)

        dialog.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                cancelTimerOnUserInteraction()
            }
            false
        }

        if (isAutoCheck) {
            textTimer.visibility = View.VISIBLE
            startTimer(textTimer)
        } else {
            textTimer.visibility = View.GONE
        }

        dialog.show()
        btnUpdate.requestFocus()
        Log.d(TAG, "🔍 Відображено діалог оновлення (isAutoCheck=$isAutoCheck, newVersion=$newVersion)")
    }

    private fun cancelTimerOnUserInteraction() {
        if (!isTimerCancelled) {
            Log.d(TAG, "Взаємодія користувача з діалогом: таймер скасовано")
            cancelTimer()
            val textTimer = dialog?.findViewById<TextView>(R.id.text_timer)
            textTimer?.visibility = View.GONE
        }
    }

    private fun startTimer(timerTextView: TextView) {
        countDownTimer = object : CountDownTimer((TIMER_SECONDS * 1000).toLong(), 1000) {
            override fun onTick(millisUntilFinished: Long) {
                val secondsLeft = (millisUntilFinished / 1000).toInt() + 1
                timerTextView.text = "Автоматичне закриття через $secondsLeft сек."
            }

            override fun onFinish() {
                if (!isTimerCancelled && dialog?.isShowing == true) {
                    Log.d(TAG, "Таймер 15 секунд вичерпано. Автоматичне закриття діалогу.")
                    dialog?.dismiss()
                    onLaterClicked()
                }
            }
        }.start()
        Log.d(TAG, "🚀 Запущено 15-секундний таймер автоматичного закриття діалогу")
    }

    private fun cancelTimer() {
        if (!isTimerCancelled) {
            isTimerCancelled = true
            countDownTimer?.cancel()
            countDownTimer = null
            Log.d(TAG, "Таймер зупинено")
        }
    }

    fun dismiss() {
        cancelTimer()
        dialog?.dismiss()
        dialog = null
    }
}
