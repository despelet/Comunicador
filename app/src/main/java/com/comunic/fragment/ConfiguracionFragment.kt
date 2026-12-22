package com.comunic.fragment

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.comunic.R
import com.comunic.session.SessionManager
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class ConfiguracionFragment : Fragment(R.layout.fragment_configuracion) {

    private lateinit var sessionManager: SessionManager

    override fun onViewCreated(
        view: View,
        savedInstanceState: Bundle?
    ) {
        super.onViewCreated(view, savedInstanceState)
        val txtSaludoCuenta = requireActivity()
            .findViewById<TextView>(R.id.txtSaludoCuenta)

        txtSaludoCuenta.visibility = View.GONE

        sessionManager = SessionManager(requireContext())

        val btnCambiarContrasena =
            view.findViewById<com.google.android.material.button.MaterialButton>(
                R.id.btnCambiarContrasena
            )

        btnCambiarContrasena.setOnClickListener {
            mostrarDialogoCambiarContrasena()
        }

        val btnControlRoles =
            view.findViewById<com.google.android.material.button.MaterialButton>(
                R.id.btnControlRoles
            )

        btnControlRoles.setOnClickListener {
            mostrarControlRoles()
        }
    }

    private fun mostrarDialogoCambiarContrasena() {

        val dialogView = layoutInflater.inflate(
            R.layout.fragment_configuracion_cambiar_contrasena,
            null
        )

        val editNuevaContrasena =
            dialogView.findViewById<TextInputEditText>(
                R.id.editNuevaContrasena
            )

        val editConfirmarContrasena =
            dialogView.findViewById<TextInputEditText>(
                R.id.editConfirmarContrasena
            )

        val nuevaContrasenaLayout =
            dialogView.findViewById<TextInputLayout>(
                R.id.nuevaContrasenaLayout
            )

        val confirmarContrasenaLayout =
            dialogView.findViewById<TextInputLayout>(
                R.id.confirmarContrasenaLayout
            )

        val btnCancelar =
            dialogView.findViewById<com.google.android.material.button.MaterialButton>(
                R.id.btnCancelar
            )

        val btnGuardar =
            dialogView.findViewById<com.google.android.material.button.MaterialButton>(
                R.id.btnGuardar
            )

        val dialog = AlertDialog.Builder(requireContext())
            .setView(dialogView)
            .create()

        btnCancelar.setOnClickListener {
            dialog.dismiss()
        }

        btnGuardar.setOnClickListener {

            val nueva =
                editNuevaContrasena.text?.toString()?.trim() ?: ""

            val confirmacion =
                editConfirmarContrasena.text?.toString()?.trim() ?: ""

            nuevaContrasenaLayout.error = null
            confirmarContrasenaLayout.error = null

            when {
                nueva.isEmpty() -> {
                    nuevaContrasenaLayout.error =
                        "Ingresá una contraseña"
                }

                confirmacion.isEmpty() -> {
                    confirmarContrasenaLayout.error =
                        "Confirmá la contraseña"
                }

                nueva != confirmacion -> {
                    confirmarContrasenaLayout.error =
                        "Las contraseñas no coinciden"
                }

                else -> {
                    sessionManager.setTutorPassword(nueva)

                    dialog.dismiss()

                    mostrarSnackbar(
                        "Contraseña actualizada",
                        TipoSnackbar.EXITO
                    )
                }
            }
        }

        dialog.setOnShowListener {

            dialog.window?.setBackgroundDrawableResource(
                android.R.color.transparent
            )

            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.90).toInt(),
                android.view.WindowManager.LayoutParams.WRAP_CONTENT
            )
        }

        dialog.show()

        dialog.window?.setBackgroundDrawableResource(
            android.R.color.transparent
        )

        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            android.view.WindowManager.LayoutParams.WRAP_CONTENT
        )

    }
    private fun mostrarControlRoles() {

        val vista = layoutInflater.inflate(
            R.layout.fragment_configuracion_control_roles,
            null
        )

        val switchControlRoles =
            vista.findViewById<androidx.appcompat.widget.SwitchCompat>(
                R.id.switchControlRoles
            )

        switchControlRoles.trackDrawable =
            ContextCompat.getDrawable(
                requireContext(),
                R.drawable.switch_track_bicom
            )

        switchControlRoles.thumbDrawable =
            ContextCompat.getDrawable(
                requireContext(),
                R.drawable.switch_thumb_bicom
            )

        val txtEstado =
            vista.findViewById<TextView>(
                R.id.txtEstado
            )

        val txtDescripcion =
            vista.findViewById<TextView>(
                R.id.txtDescripcion
            )

        val btnCancelar =
            vista.findViewById<com.google.android.material.button.MaterialButton>(
                R.id.btnCancelar
            )

        val btnGuardar =
            vista.findViewById<com.google.android.material.button.MaterialButton>(
                R.id.btnGuardar
            )

        // Estado actualmente guardado
        val estadoInicial =
            sessionManager.isRoleControlEnabled()

        // Mostramos el estado guardado inicialmente
        switchControlRoles.isChecked = estadoInicial

        actualizarTextoControlRoles(
            estadoInicial,
            txtEstado,
            txtDescripcion
        )

        // El switch SOLO cambia visualmente.
        // Todavía no guardamos nada.
        switchControlRoles.setOnCheckedChangeListener { _, activado ->

            actualizarTextoControlRoles(
                activado,
                txtEstado,
                txtDescripcion
            )
        }

        val dialog = androidx.appcompat.app.AlertDialog.Builder(
            requireContext()
        )
            .setView(vista)
            .create()

        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawableResource(
                android.R.color.transparent
            )

            dialog.window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.90).toInt(),
                android.view.WindowManager.LayoutParams.WRAP_CONTENT
            )
        }

        // CANCELAR → descarta los cambios
        btnCancelar.setOnClickListener {
            dialog.dismiss()
        }

        // GUARDAR → recién acá persistimos el cambio
        btnGuardar.setOnClickListener {

            val nuevoEstado =
                switchControlRoles.isChecked

            sessionManager.setRoleControlEnabled(
                nuevoEstado
            )

            dialog.dismiss()

            mostrarSnackbar(
                "Cambios guardados",
                TipoSnackbar.EXITO
            )
        }

        dialog.show()

        dialog.window?.setBackgroundDrawableResource(
            android.R.color.transparent
        )

        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.90).toInt(),
            android.view.WindowManager.LayoutParams.WRAP_CONTENT
        )
    }

    private fun mostrarSnackbar(
        mensaje: String,
        tipo: TipoSnackbar
    ) {
        val rootView = requireActivity().findViewById<View>(
            android.R.id.content
        )

        val snackbar = Snackbar.make(
            rootView,
            mensaje,
            Snackbar.LENGTH_SHORT
        )

        val color = when (tipo) {
            TipoSnackbar.EXITO ->
                ContextCompat.getColor(
                    requireContext(),
                    R.color.color_success
                )

            TipoSnackbar.ERROR ->
                ContextCompat.getColor(
                    requireContext(),
                    com.google.android.material.R.color.design_default_color_error
                )

            TipoSnackbar.ADVERTENCIA ->
                ContextCompat.getColor(
                    requireContext(),
                    R.color.color_warning
                )
        }

        snackbar.setBackgroundTint(color)
        snackbar.setTextColor(Color.WHITE)
        snackbar.show()

        val textView = snackbar.view.findViewById<TextView>(
            com.google.android.material.R.id.snackbar_text
        )

        when (tipo) {
            TipoSnackbar.EXITO ->
                textView.setCompoundDrawablesWithIntrinsicBounds(
                    R.drawable.ic_check,
                    0,
                    0,
                    0
                )

            TipoSnackbar.ADVERTENCIA ->
                textView.setCompoundDrawablesWithIntrinsicBounds(
                    R.drawable.ic_warning,
                    0,
                    0,
                    0
                )

            TipoSnackbar.ERROR ->
                textView.setCompoundDrawablesWithIntrinsicBounds(
                    R.drawable.ic_error,
                    0,
                    0,
                    0
                )
        }

        textView.compoundDrawablePadding = 16
    }
    enum class TipoSnackbar {
        EXITO,
        ERROR,
        ADVERTENCIA
    }

    private fun actualizarTextoControlRoles(
        activado: Boolean,
        txtEstado: TextView,
        txtDescripcion: TextView
    ) {

        if (activado) {

            txtEstado.text = "Activado"

            txtDescripcion.text =
                "Las funciones protegidas requieren la contraseña de tutor. El usuario no podrá editar ni eliminar elementos protegidos."

        } else {

            txtEstado.text = "Desactivado"

            txtDescripcion.text =
                "Las funciones protegidas quedan disponibles sin contraseña. Tanto el usuario como el tutor podrán editar y eliminar elementos."
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()

        activity?.findViewById<TextView>(R.id.txtSaludoCuenta)
            ?.visibility = View.VISIBLE
    }


}

