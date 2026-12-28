package dev.andikune.iokorokorotv

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private val backgroundColor = Color.rgb(13, 14, 43)
    private val accent = Color.rgb(133, 61, 255)
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = backgroundColor
        window.navigationBarColor = backgroundColor
        buildScreen()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(backgroundColor)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(22, 12, 22, 12)
            setBackgroundColor(Color.rgb(16, 17, 49))
        }
        header.addView(label("🎤 iOKoro-KoroTV", 23, Color.WHITE, true), LinearLayout.LayoutParams(0, 54, 1f))
        listOf("⌂  Beranda", "⌕  Cari Lagu", "♫  Antrian", "♡  Favorit", "⚙").forEachIndexed { index, title ->
            val item = label(title, 15, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                setPadding(12, 12, 12, 12)
                isFocusable = true
                isClickable = true
                background = rounded(if (index == 0) accent else Color.TRANSPARENT, 22)
                setOnClickListener { showSection(index) }
            }
            header.addView(item, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, 48))
        }
        root.addView(header, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 18, 22, 24)
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        showHome()
    }

    private fun showSection(index: Int) {
        when (index) {
            0 -> showHome()
            1 -> showSearch()
            2 -> showMessage("Antrean", "Lagu yang kamu tambahkan akan muncul di sini.")
            3 -> showMessage("Favorit", "Lagu favorit akan tersimpan di perangkat ini.")
            else -> showMessage("Pengaturan", "Pengaturan pemutaran dan tampilan akan tersedia di sini.")
        }
    }

    private fun showHome() {
        content.removeAllViews()
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(30, 24, 30, 24)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Color.rgb(69, 22, 145), Color.rgb(28, 89, 190))).apply { cornerRadius = 24f }
        }
        hero.addView(label("Karaoke Pilihan Hari Ini", 30, Color.WHITE, true))
        hero.addView(label("Pilih lagu dan mulai bernyanyi", 18, Color.rgb(225, 218, 255), false))
        hero.addView(label("Pencarian diprioritaskan untuk karaoke, instrumental, minus one dan backing track.", 13, Color.WHITE, false))
        content.addView(hero, LinearLayout.LayoutParams.MATCH_PARENT, 164)
        addSectionTitle("Lagu Populer")
        addEmptyCard("Cari lagu karaoke untuk mulai mengisi daftar populer.")
        addSectionTitle("Kategori")
        val categories = listOf("♫  Pop Indonesia", "♬  Dangdut", "🎸  Barat", "♧  Duet", "▣  Lagu Nostalgia")
        val horizontal = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        categories.forEachIndexed { i, name ->
            val colors = intArrayOf(0xFF6535C7.toInt(), 0xFFB12D91.toInt(), 0xFF285BC5.toInt(), 0xFF168F9F.toInt(), 0xFF9C7042.toInt())
            val card = label(name, 17, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                setPadding(22, 20, 22, 20)
                background = rounded(colors[i], 18)
                isFocusable = true
            }
            row.addView(card, LinearLayout.LayoutParams(220, 82).apply { setMargins(0, 0, 12, 0) })
        }
        horizontal.addView(row)
        content.addView(horizontal)
        addSectionTitle("Lagu Terbaru")
        addEmptyCard("Hasil YouTube yang terverifikasi sebagai konten karaoke akan ditampilkan di sini.")
        addSectionTitle("Terakhir Diputar")
        addEmptyCard("Belum ada riwayat pemutaran.")
    }

    private fun showSearch() {
        content.removeAllViews()
        addSectionTitle("Cari Lagu Karaoke")
        val input = android.widget.EditText(this).apply {
            hint = "Masukkan judul lagu atau penyanyi"
            setHintTextColor(0xFFB7B5D0.toInt())
            setTextColor(Color.WHITE)
            textSize = 18f
            setSingleLine(true)
            setPadding(18, 14, 18, 14)
            background = rounded(0xFF24244F.toInt(), 14)
        }
        content.addView(input, LinearLayout.LayoutParams.MATCH_PARENT, 58)
        addEmptyCard("Pencarian YouTube akan dihubungkan melalui adapter karaoke setelah audit kompatibilitas resolver.")
    }

    private fun showMessage(title: String, message: String) {
        content.removeAllViews()
        addSectionTitle(title)
        addEmptyCard(message)
    }

    private fun addSectionTitle(title: String) {
        content.addView(label(title, 23, Color.WHITE, true).apply { setPadding(0, 18, 0, 10) })
    }

    private fun addEmptyCard(message: String) {
        val card = label(message, 15, 0xFFD5D2EF.toInt(), false).apply {
            setPadding(18, 18, 18, 18)
            background = rounded(0xFF202047.toInt(), 14)
        }
        content.addView(card, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    private fun label(text: String, size: Int, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
        }

    private fun rounded(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius.toFloat() }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) return super.onKeyDown(keyCode, event)
        return super.onKeyDown(keyCode, event)
    }
}
