package com.rangi.servers

import android.content.Context
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView

// One rank: the text shown and its color
data class Rank(val name: String, val color: Int)

object Ranks {
    // Change any color code here to change that rank color
    val list = listOf(
        Rank("[Вип]", Color.parseColor("#55FF55")),
        Rank("[Премиум]", Color.parseColor("#FF7EB6")),
        Rank("[Креатив]", Color.parseColor("#3D7BFF")),
        Rank("[Модератор]", Color.parseColor("#00C8FF")),
        Rank("[Админ]", Color.parseColor("#FF9800")),
        Rank("[Оператор]", Color.parseColor("#D64550")),
        Rank("[OP]", Color.parseColor("#FF1111")),
        Rank("[Господин]", Color.parseColor("#E040FB")),
        Rank("[Создатель]", Color.parseColor("#7FB3D5")),
        Rank("[Владелец]", Color.parseColor("#0B7A2E")),
        Rank("[Властелин]", Color.parseColor("#E53935")),
        Rank("[Спонсор]", Color.parseColor("#1F4FFF"))
    )
}

// Shows each rank in its own color inside the dropdown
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
