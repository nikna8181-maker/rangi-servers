package com.rangi.servers

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView

// Single rank entry with its display label and color
data class Rank(val name: String, val color: Int)

object Ranks {
    // Rank list ordered with requested colors
    val list = listOf(
        Rank("[Вип]", Color.parseColor("#55FF55")),        // Green
        Rank("[Премиум]", Color.parseColor("#FF7EB6")),    // Pink
        Rank("[Креатив]", Color.parseColor("#2979FF")),    // Blue
        Rank("[Модератор]", Color.parseColor("#00B0FF")),  // Bright blue
        Rank("[Админ]", Color.parseColor("#FF9800")),      // Orange
        Rank("[Оператор]", Color.parseColor("#C85A64")),   // Cool red
        Rank("[OP]", Color.parseColor("#FF0000")),         // Bright red
        Rank("[Господин]", Color.parseColor("#FF69B4")),   // Pink
        Rank("[Создатель]", Color.parseColor("#6BA4D9")),  // Cool blue
        Rank("[Владелец]", Color.parseColor("#0A5C24")),   // Dark green
        Rank("[Властелин]", Color.parseColor("#E53935")),  // Red
        Rank("[Спонсор]", Color.parseColor("#1E6BFF"))    // Blue
    )
}

// Adapter rendering each rank with its assigned color in the dropdown
class RankAdapter(context: Context) :
    ArrayAdapter<Rank>(context, android.R.layout.simple_spinner_item, Ranks.list) {

    private fun style(view: View, position: Int): View {
        val tv = view as TextView
        val rank = Ranks.list[position]
        tv.text = rank.name
        tv.setTextColor(rank.color)
        tv.textSize = 18f
        tv.setPadding(32, 24, 32, 24)
        return tv
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        return style(super.getView(position, convertView, parent), position)
    }

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
        val v = super.getDropDownView(position, convertView, parent)
        v.setBackgroundColor(Color.parseColor("#1A1030"))
        return style(v, position)
    }
}
