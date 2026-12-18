/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.activities

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.amaze.filemanager.R
import com.amaze.filemanager.lan.QrCodeUtils
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** In-app QR scanner built on CameraX + ZXing. Returns the decoded text via [EXTRA_RESULT]. */
class QrScanActivity : AppCompatActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var torchButton: ImageButton
    private lateinit var permissionPanel: View
    private lateinit var permissionButton: AppCompatButton
    private lateinit var backButton: ImageButton

    private var camera: Camera? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var cameraFuture: ListenableFuture<ProcessCameraProvider>? = null
    private lateinit var cameraExecutor: ExecutorService
    private val decodeLock = AtomicBoolean(false)
    @Volatile private var handled = false
    private var torchOn = false
    private var permissionRequested = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCamera()
            } else {
                showPermissionPanel()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_qr_scan)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        cameraExecutor = Executors.newSingleThreadExecutor()
        previewView = findViewById(R.id.qrPreview)
        torchButton = findViewById(R.id.qrTorchButton)
        permissionPanel = findViewById(R.id.qrPermissionPanel)
        permissionButton = findViewById(R.id.qrGrantButton)
        backButton = findViewById(R.id.qrBackButton)

        backButton.setOnClickListener { finish() }
        permissionButton.setOnClickListener { requestCameraPermission() }
        torchButton.setOnClickListener { toggleTorch() }
        torchButton.visibility = View.GONE

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            showPermissionPanel()
            if (savedInstanceState == null) requestCameraPermission()
        }
    }

    private fun requestCameraPermission() {
        if (permissionRequested) return
        permissionRequested = true
        permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    private fun showPermissionPanel() {
        permissionPanel.visibility = View.VISIBLE
        previewView.visibility = View.INVISIBLE
        torchButton.visibility = View.GONE
        permissionRequested = false
    }

    private fun startCamera() {
        permissionPanel.visibility = View.GONE
        previewView.visibility = View.VISIBLE
        val future = ProcessCameraProvider.getInstance(this)
        cameraFuture = future
        future.addListener(
            {
                try {
                    val provider = future.get()
                    cameraProvider = provider
                    val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                    val analysis =
                        ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                    analysis.setAnalyzer(cameraExecutor) { proxy -> analyze(proxy) }
                    provider.unbindAll()
                    val bound =
                        provider.bindToLifecycle(
                            this,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis,
                        )
                    camera = bound
                    torchButton.visibility =
                        if (bound.cameraInfo.hasFlashUnit()) View.VISIBLE else View.GONE
                } catch (e: Exception) {
                    Toast.makeText(this, R.string.lan_scan_unavailable, Toast.LENGTH_SHORT).show()
                    finish()
                }
            },
            ContextCompat.getMainExecutor(this),
        )
    }

    private fun analyze(proxy: ImageProxy) {
        if (handled || !decodeLock.compareAndSet(false, true)) {
            proxy.close()
            return
        }
        try {
            val mediaImage = proxy.image
            if (mediaImage != null && mediaImage.planes.isNotEmpty()) {
                val plane = mediaImage.planes[0]
                val width = proxy.width
                val height = proxy.height
                if (width > 0 && height > 0) {
                    val yPlane = QrCodeUtils.extractYPlane(plane.buffer, width, height, plane.rowStride)
                    val text = QrCodeUtils.decodeYuv(yPlane, width, height, proxy.imageInfo.rotationDegrees)
                    if (!text.isNullOrBlank()) {
                        handled = true
                        runOnUiThread { deliverResult(text.trim()) }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            decodeLock.set(false)
            proxy.close()
        }
    }

    private fun deliverResult(text: String) {
        if (isFinishing || isDestroyed || !handled) return
        setResult(RESULT_OK, Intent().putExtra(EXTRA_RESULT, text))
        finish()
    }

    private fun toggleTorch() {
        val bound = camera ?: return
        if (!bound.cameraInfo.hasFlashUnit()) return
        torchOn = !torchOn
        bound.cameraControl.enableTorch(torchOn)
        torchButton.setImageResource(if (torchOn) R.drawable.ic_flash_on_24 else R.drawable.ic_flash_off_24)
        torchButton.alpha = if (torchOn) 1f else 0.85f
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        if (::cameraExecutor.isInitialized) cameraExecutor.shutdown()
    }

    companion object {
        const val EXTRA_RESULT = "neko_qr_result"
    }
}
