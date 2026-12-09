package com.scrcpydex.tv.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.util.LruCache
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.scrcpydex.tv.R
import kotlin.math.roundToInt

/** Native TV adaptation of the desktop ThemeColors/ThemeControls design language. */
internal class TvUi(private val context: Context) {
    private fun color(id: Int)=context.getColor(id)
    val canvas=color(R.color.tv_canvas)
    val well=color(R.color.tv_well)
    val card=color(R.color.tv_card)
    val elevated=color(R.color.tv_elevated)
    val control=color(R.color.tv_control)
    val primary=color(R.color.tv_primary)
    val secondary=color(R.color.tv_secondary)
    val accent=color(R.color.tv_accent)
    private val border=color(R.color.tv_border)
    private val danger=color(R.color.tv_danger)
    private val artworkCache=object : LruCache<String,Bitmap>(8*1024*1024) {
        override fun sizeOf(key: String,value: Bitmap): Int=value.byteCount
    }
    fun dp(n: Int)=(n*context.resources.displayMetrics.density).roundToInt()
    fun column()=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    fun row()=LinearLayout(context).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
    fun weighted(startMargin: Int=0)=LinearLayout.LayoutParams(0,-2,1f).apply { marginStart=dp(startMargin) }
    fun text(value: String,size: Float,color: Int=primary,bold: Boolean=false)=TextView(context).apply {
        text=value; setTextSize(TypedValue.COMPLEX_UNIT_SP,size); setTextColor(color)
        typeface=Typeface.create("sans-serif",if (bold) Typeface.BOLD else Typeface.NORMAL)
        includeFontPadding=false
    }
    fun panel(fill: Int,radius: Int,stroke: Int=border,strokeDp: Int=1)=GradientDrawable().apply {
        setColor(fill); cornerRadius=dp(radius).toFloat(); setStroke(dp(strokeDp),stroke)
    }
    fun rule()=View(context).apply { setBackgroundColor(border) }
    fun button(label: String,primary: Boolean=false,destructive: Boolean=false,icon: Int=0,click: ()->Unit)=Button(context).apply {
        text=label
        isAllCaps=false
        textSize=16f
        minHeight=dp(54)
        minimumHeight=dp(54)
        isFocusable=true
        isClickable=true
        setPadding(dp(12),dp(8),dp(12),dp(8))
        stateListAnimator=null
        val fill=when { primary -> accent; destructive -> Color.rgb(42,23,23); else -> control }
        val normalStroke=when { primary -> color(R.color.tv_accent_border); destructive -> danger; else -> border }
        backgroundTintList=null
        background=StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled),panel(control,14,border))
            addState(intArrayOf(android.R.attr.state_pressed),panel(color(R.color.tv_selected),14,accent,3))
            addState(intArrayOf(android.R.attr.state_focused),panel(if (primary) accent else color(R.color.tv_selected),14,Color.WHITE,3))
            addState(intArrayOf(),panel(fill,14,normalStroke))
        }
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf(android.R.attr.state_pressed),intArrayOf()),
            intArrayOf(secondary,this@TvUi.primary,if (primary) canvas else this@TvUi.primary)))
        if (icon!=0) {
            val drawable=context.getDrawable(icon)?.mutate()
            drawable?.setBounds(0,0,dp(20),dp(20))
            drawable?.setTint(if (primary) canvas else this@TvUi.primary)
            setCompoundDrawablesRelative(drawable,null,null,null)
            compoundDrawablePadding=dp(8)
        }
        setOnClickListener { click() }
    }
    fun image(path: String?,description: String)=ImageView(context).apply {
        contentDescription=description
        scaleType=ImageView.ScaleType.FIT_CENTER
        setImage(this,path)
    }
    fun setImage(view: ImageView,path: String?) {
        val bitmap=path?.let { key -> artworkCache.get(key) ?: runCatching {
            context.assets.open(key).use { input -> BitmapFactory.decodeStream(input) }
        }.getOrNull()?.also { artworkCache.put(key,it) } }
        if (bitmap!=null) view.setImageBitmap(bitmap) else view.setImageResource(R.drawable.tv_phone)
    }
}
