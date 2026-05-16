package io.github.sebgh0.stickerexporter


import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import  androidx.appcompat.app.AppCompatActivity

class SetupActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Si ya tiene token, ir directo a MainActivity
        val token = getSharedPreferences("prefs", MODE_PRIVATE).getString("token", "")
        if (!token.isNullOrEmpty()) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }


        setContentView(R.layout.activity_setup)

        val etToken = findViewById<EditText>(R.id.etToken)
        val btnSave = findViewById<Button>(R.id.btnSaveToken)

        btnSave.setOnClickListener {
            val token = etToken.text.toString().trim()
            if (token.isEmpty()) {
                Toast.makeText(this, "Ingresa el token", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            // Guardar token en SharedPreferences
            getSharedPreferences("prefs", MODE_PRIVATE)
                .edit()
                .putString("token", token)
                .apply()

            // Ir a MainActivity
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        }
    }
}