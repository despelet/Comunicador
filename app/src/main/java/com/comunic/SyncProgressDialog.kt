package com.comunic.dialog

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.DialogFragment
import com.comunic.R
import com.google.android.material.button.MaterialButton
import java.io.File

class SyncProgressDialog : DialogFragment() {

    private lateinit var txtTitulo: TextView
    private lateinit var txtEstado: TextView
    private lateinit var txtDetalle: TextView
    private lateinit var txtContador: TextView
    private lateinit var txtPorcentaje: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnAceptar: MaterialButton
    private lateinit var btnCerrar: ImageButton
    var onCancelSync: (() -> Unit)? = null

    private lateinit var btnCompartir: MaterialButton
    private var archivoDiagnostico: File? = null

    override fun onCreateDialog(
        savedInstanceState: Bundle?
    ): Dialog {

        isCancelable = false

        return Dialog(requireContext()).apply {
            setCanceledOnTouchOutside(false)
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setBackgroundDrawable(
                ColorDrawable(Color.TRANSPARENT)
            )
            val margin = (20 * resources.displayMetrics.density).toInt()
            setLayout(
                resources.displayMetrics.widthPixels - (margin * 2),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {

        val view =
            inflater.inflate(
                R.layout.sync_dialog_process,
                container,
                false
            )

        txtTitulo = view.findViewById(R.id.txtTitulo)
        txtEstado = view.findViewById(R.id.txtEstado)
        txtDetalle = view.findViewById(R.id.txtDetalle)
       txtContador = view.findViewById(R.id.txtContador)
        txtPorcentaje = view.findViewById(R.id.txtPorcentaje)
        progressBar = view.findViewById(R.id.progressBar)
        btnAceptar = view.findViewById(R.id.btnAceptar)
        btnAceptar.setOnClickListener {
            dismiss()
        }
        btnCerrar = view.findViewById(R.id.btnCerrar)
        btnCerrar.setOnClickListener {
            onCancelSync?.invoke()
            dismiss()
        }
        btnCompartir = view.findViewById(
            R.id.btnCompartirDiagnostico
        )
        btnCompartir.setOnClickListener {
            archivoDiagnostico?.let { archivo ->
                compartirDiagnostico(archivo)
            }
        }
        btnCompartir.visibility = View.GONE
        btnCompartir.isEnabled = false

        return view
    }

    fun updateProgress(
        current: Int,
        total: Int,
        estado: String,
        detalle: String
    ) {

        activity?.runOnUiThread {

            val porcentaje =
                if (total > 0) {
                    (current * 100) / total
                } else {
                    0
                }

            txtEstado.text = estado
            txtDetalle.text = detalle
            txtContador.text = "$current / $total"
            txtPorcentaje.text = "$porcentaje%"
            progressBar.isIndeterminate = false
            progressBar.progress = porcentaje
        }
    }

    fun showIndeterminate(
        estado: String
    ) {

        activity?.runOnUiThread {

            txtEstado.text = estado
            txtDetalle.text = ""
            txtPorcentaje.text = ""
            progressBar.isIndeterminate = true
        }
    }

    fun finishSuccess(
        mensaje: String
    ) {

        activity?.runOnUiThread {

            txtTitulo.text = "Sincronización completada"
            txtEstado.text = mensaje
            txtPorcentaje.text = "100%"
            progressBar.isIndeterminate = false
            progressBar.progress = 100

            txtDetalle.visibility = View.GONE
            btnAceptar.visibility = View.VISIBLE
        }
    }

    fun finishError(
        mensaje: String,
        archivo: File? = null
    ) {
        activity?.runOnUiThread {
            txtTitulo.text = "Error de sincronización"
            txtEstado.text = mensaje

            progressBar.isIndeterminate = false

            txtDetalle.visibility = View.VISIBLE
            txtDetalle.text = if (archivo?.exists() == true) {
                "Podés compartir el archivo de diagnóstico para analizar el error."
            } else {
                "No se pudo generar el archivo de diagnóstico."
            }

            btnAceptar.visibility = View.VISIBLE
            btnCompartir.visibility = View.VISIBLE

            archivoDiagnostico = archivo
            btnCompartir.isEnabled = archivoDiagnostico?.exists() == true

            btnCerrar.visibility = View.GONE
        }
    }

    private fun compartirDiagnostico(archivo: File) {

        if (!archivo.exists()) {
            Toast.makeText(
                requireContext(),
                "El archivo de diagnóstico no está disponible",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        try {
            val uri = FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                archivo
            )

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Error de sincronización BiCom")
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Adjunto el diagnóstico técnico de un error de sincronización de BiCom."
                )
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(
                    requireContext().contentResolver,
                    archivo.name,
                    uri
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            startActivity(
                Intent.createChooser(
                    intent,
                    "Compartir diagnóstico de BiCom"
                )
            )

        } catch (e: Exception) {
            Log.e(
                "SyncProgressDialog",
                "Error compartiendo diagnóstico",
                e
            )

            Toast.makeText(
                requireContext(),
                "No se pudo abrir el menú para compartir",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}