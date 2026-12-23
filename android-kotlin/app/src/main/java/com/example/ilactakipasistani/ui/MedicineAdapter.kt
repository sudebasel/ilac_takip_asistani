package com.example.ilactakipasistani.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.PopupMenu
import androidx.recyclerview.widget.RecyclerView
import com.example.ilactakipasistani.R
import com.example.ilactakipasistani.data.MedicineStorage
import com.example.ilactakipasistani.model.MedicineItem

class MedicineAdapter(
    private var items: List<MedicineItem>,
    private val onOpenGrandma: (MedicineItem) -> Unit,
    private val onTestAlarm: (MedicineItem) -> Unit,
    private val onDelete: (MedicineItem) -> Unit
) : RecyclerView.Adapter<MedicineAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivThumb: ImageView = view.findViewById(R.id.ivThumb)
        val tvName: TextView = view.findViewById(R.id.tvName)
        val tvTimeDose: TextView = view.findViewById(R.id.tvTimeDose)
        val tvColorNote: TextView = view.findViewById(R.id.tvColorNote)
        val tvStatus: TextView = view.findViewById(R.id.tvStatus)
        val btnOpenGrandma: Button = view.findViewById(R.id.btnOpenGrandma)
        val btnMore: ImageButton = view.findViewById(R.id.btnMore)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_medicine, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.tvName.text = item.name
        holder.tvTimeDose.text = "Saat: ${item.scheduleTimes.joinToString(", ")}  •  ${item.dose}"
        val noteText = item.note.ifBlank { "Not yok" }
        holder.tvColorNote.text = "Kutu: ${item.colorName}  •  $noteText"
        holder.tvStatus.text = "Son Durum: ${item.lastStatus}"

        val bmp = MedicineStorage.decodeScaledBitmap(item.photoPath, maxSize = 240)
        if (bmp != null) {
            holder.ivThumb.setImageBitmap(bmp)
        } else {
            holder.ivThumb.setImageResource(R.drawable.ic_launcher_pill)
        }

        holder.itemView.setOnClickListener { onOpenGrandma(item) }
        holder.btnOpenGrandma.setOnClickListener { onOpenGrandma(item) }
        holder.btnMore.setOnClickListener { anchor ->
            val popup = PopupMenu(anchor.context, anchor)
            popup.menu.add(0, MENU_TEST_ALARM, 0, "Hatırlatıcıyı Dene")
            popup.menu.add(0, MENU_DELETE, 1, "Sil")
            popup.setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    MENU_TEST_ALARM -> {
                        onTestAlarm(item)
                        true
                    }
                    MENU_DELETE -> {
                        onDelete(item)
                        true
                    }
                    else -> false
                }
            }
            popup.show()
        }
    }

    companion object {
        private const val MENU_TEST_ALARM = 1
        private const val MENU_DELETE = 2
    }

    override fun getItemCount(): Int = items.size

    fun updateData(newItems: List<MedicineItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
