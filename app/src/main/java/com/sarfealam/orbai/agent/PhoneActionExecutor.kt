package com.sarfealam.orbai.agent

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.sarfealam.orbai.ai.AgentActionPlan

object PhoneActionExecutor {

    fun execute(context: Context, plan: AgentActionPlan): String {
        return when (plan.action) {
            "OPEN_APP" -> openApp(context, plan.target)
            "YOUTUBE_SEARCH" -> searchYouTube(context, plan.target)
            "CALL_CONTACT" -> callContact(context, plan.target)
            "DIAL_NUMBER" -> dialOrCallNumber(context, plan.target)
            "TAP_TEXT" -> {
                val ok = OrbAccessibilityService.instance?.findAndClickText(plan.target) == true
                if (ok) "'${plan.target}' पर टैप कर दिया।" else "'${plan.target}' स्क्रीन पर नहीं मिला (Accessibility चेक करें)।"
            }
            "SCROLL_DOWN" -> {
                val ok = OrbAccessibilityService.instance?.scrollScreen(true) == true
                if (ok) "नीचे स्क्रॉल कर दिया।" else "Accessibility चालू करें।"
            }
            "SCROLL_UP" -> {
                val ok = OrbAccessibilityService.instance?.scrollScreen(false) == true
                if (ok) "ऊपर स्क्रॉल कर दिया।" else "Accessibility चालू करें।"
            }
            "BACK" -> {
                OrbAccessibilityService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                "पीछे आ गए।"
            }
            "HOME" -> {
                OrbAccessibilityService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                "होम स्क्रीन पर आ गए।"
            }
            else -> plan.replyHi
        }
    }

    private fun openApp(context: Context, query: String): String {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return "कौन-सा ऐप खोलना है?"
        val pm = context.packageManager
        val apps = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        val match = apps.firstOrNull { app ->
            val label = pm.getApplicationLabel(app).toString().lowercase()
            label == q || label.contains(q)
        }
        val launchIntent = match?.let { pm.getLaunchIntentForPackage(it.packageName) }
        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            "${pm.getApplicationLabel(match)} खोल दिया।"
        } else {
            "'$query' नाम का ऐप फोन में नहीं मिला।"
        }
    }

    private fun searchYouTube(context: Context, query: String): String {
        val encoded = Uri.encode(query.trim())
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=$encoded")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return "YouTube पर '$query' खोज रहे हैं।"
    }

    private fun callContact(context: Context, nameOrNumber: String): String {
        val clean = nameOrNumber.trim()
        if (clean.all { it.isDigit() || it == '+' || it == ' ' } && clean.length >= 3) {
            return dialOrCallNumber(context, clean)
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return "कॉल लगाने के लिए Contacts परमिशन दें।"
        }
        val cursor = context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$clean%"),
            null
        )
        cursor?.use {
            if (it.moveToFirst()) {
                val foundName = it.getString(0)
                val number = it.getString(1)
                return dialOrCallNumber(context, number, foundName)
            }
        }
        return "'$clean' नाम का नंबर Contacts में नहीं मिला।"
    }

    private fun dialOrCallNumber(context: Context, number: String, displayName: String? = null): String {
        val hasCall = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (hasCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val intent = Intent(action, Uri.parse("tel:${Uri.encode(number)}")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        val label = displayName ?: number
        return if (hasCall) "$label को कॉल लगा रहे हैं..." else "$label का नंबर डायलर में खोल दिया।"
    }
}
