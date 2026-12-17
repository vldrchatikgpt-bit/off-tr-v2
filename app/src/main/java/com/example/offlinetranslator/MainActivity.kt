package com.example.offlinetranslator

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import java.io.File
import java.util.Locale

class MainActivity : Activity() {
    private data class Phrase(val source: String, val target: String)

    private val phrases = mutableListOf<Phrase>()
    private val shown = mutableListOf<Phrase>()
    private val codes = TranslateLanguage.getAllLanguages().sortedBy { name(it) }
    private var translator: Translator? = null

    private lateinit var from: Spinner
    private lateinit var to: Spinner
    private lateinit var input: EditText
    private lateinit var output: TextView
    private lateinit var search: EditText
    private lateinit var adapter: ArrayAdapter<String>
    private val file by lazy { File(filesDir, "phrases.tsv") }

    private fun name(code: String) =
        Locale(code).getDisplayLanguage(Locale("ru")).replaceFirstChar { it.uppercase() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        fun spinner(selected: String) = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item, codes.map { name(it) })
            setSelection(codes.indexOf(selected))
        }
        fun button(title: String, action: () -> Unit) = Button(this).apply {
            text = title
            setOnClickListener { action() }
        }
        fun row(vararg views: View) = LinearLayout(this).apply {
            views.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }

        from = spinner(TranslateLanguage.RUSSIAN)
        to = spinner(TranslateLanguage.ENGLISH)
        input = EditText(this).apply { hint = "Введите текст"; minLines = 2; maxLines = 4 }
        output = TextView(this).apply { textSize = 20f; setTextIsSelectable(true) }
        search = EditText(this).apply { hint = "Поиск по моим фразам"; setSingleLine() }

        root.addView(row(from, button("⇄") {
            val a = from.selectedItemPosition
            from.setSelection(to.selectedItemPosition)
            to.setSelection(a)
        }, to))
        root.addView(input)
        root.addView(row(button("Перевести") { translate() },
            button("Скачать языки") { download() }))
        root.addView(output)
        root.addView(row(button("Сохранить фразу") { saveCurrent() },
            button("Загрузить файл") { pickFile() }))
        root.addView(search)

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        val list = ListView(this)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, i, _ ->
            input.setText(shown[i].source)
            output.text = shown[i].target
        }
        root.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = refresh()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        if (file.exists()) addLines(file.readLines())
        refresh()
    }

    private fun client(): Translator {
        translator?.close()
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(codes[from.selectedItemPosition])
            .setTargetLanguage(codes[to.selectedItemPosition])
            .build()
        return Translation.getClient(options).also { translator = it }
    }

    private fun download() {
        output.text = "Скачиваю языки, нужен интернет…"
        client().downloadModelIfNeeded()
            .addOnSuccessListener { output.text = "Готово, можно переводить без интернета" }
            .addOnFailureListener { output.text = "Не удалось скачать: ${it.message}" }
    }

    private fun translate() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return

        // Сначала ищем среди своих фраз (в обе стороны)
        val own = phrases.firstOrNull { it.source.equals(text, true) }?.target
            ?: phrases.firstOrNull { it.target.equals(text, true) }?.source
        if (own != null) { output.text = own; return }

        if (from.selectedItemPosition == to.selectedItemPosition) { output.text = text; return }

        output.text = "Перевожу…"
        client().translate(text)
            .addOnSuccessListener { output.text = it }
            .addOnFailureListener {
                output.text = "Не получилось. Нажмите «Скачать языки» при интернете.\n${it.message}"
            }
    }

    private fun addLines(lines: List<String>): Int {
        var count = 0
        for (line in lines) {
            val parts = line.removePrefix("\uFEFF").split('\t', ';', limit = 2)
            if (parts.size < 2) continue
            val p = Phrase(parts[0].trim(), parts[1].trim())
            if (p.source.isEmpty() || p.target.isEmpty()) continue
            phrases.removeAll { it.source.equals(p.source, true) }
            phrases.add(p)
            count++
        }
        return count
    }

    private fun persist() {
        file.writeText(phrases.joinToString("\n") { "${it.source}\t${it.target}" })
        refresh()
    }

    private fun refresh() {
        val q = search.text.toString().trim()
        shown.clear()
        shown.addAll(phrases.filter { it.source.contains(q, true) || it.target.contains(q, true) })
        adapter.clear()
        adapter.addAll(shown.map { "${it.source} — ${it.target}" })
    }

    private fun saveCurrent() {
        val a = input.text.toString().replace('\n', ' ').replace(';', ',').trim()
        val b = output.text.toString().replace('\n', ' ').trim()
        if (a.isEmpty() || b.isEmpty()) return
        addLines(listOf("$a\t$b"))
        persist()
        Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show()
    }

    private fun pickFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
        startActivityForResult(intent, 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != 1 || resultCode != RESULT_OK) return
        try {
            val lines = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readLines() }
            val n = addLines(lines)
            persist()
            Toast.makeText(this, "Загружено фраз: $n", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Ошибка: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        translator?.close()
        super.onDestroy()
    }
}
