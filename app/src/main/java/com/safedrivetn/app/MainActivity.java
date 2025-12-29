package com.safedrivetn.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private PreviewView previewView;
    private Button btnStartStop, btnHistorique;
    private TextView tvStatus, tvCompteur;
    private boolean isDetecting = false;
    private MediaPlayer mediaPlayer;
    private Vibrator vibrator;
    private AlertDatabaseHelper dbHelper;

    private int yeuxFermesCompteur = 0;
    private long debutSomnolence = 0;
    private static final int FRAMES_AVANT_ALARME = 20; // ~1 seconde à 20 FPS
    private static final int REQUEST_CAMERA = 100;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        previewView = findViewById(R.id.previewView);
        btnStartStop = findViewById(R.id.btnStartStop);
        btnHistorique = findViewById(R.id.btnHistorique);
        tvStatus = findViewById(R.id.tvStatus);
        tvCompteur = findViewById(R.id.tvCompteur);

        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        dbHelper = new AlertDatabaseHelper(this);

        mediaPlayer = MediaPlayer.create(this, R.raw.alarme);
        if (mediaPlayer != null) mediaPlayer.setLooping(true);

        mettreAJourCompteur();

        btnStartStop.setOnClickListener(v -> {
            if (isDetecting) stopDetection();
            else demanderEtDemarrerDetection();
        });

        btnHistorique.setOnClickListener(v -> montrerHistoriqueEtPDF());

        // Demande permission caméra
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
        }
    }

    private void demanderEtDemarrerDetection() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startDetection();
        } else {
            Toast.makeText(this, "Permission caméra nécessaire !", Toast.LENGTH_LONG).show();
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.CAMERA}, REQUEST_CAMERA);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CAMERA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Caméra autorisée", Toast.LENGTH_SHORT).show();
                if (!isDetecting) startDetection();
            } else {
                Toast.makeText(this, "Sans caméra, l'app ne peut pas fonctionner", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void startDetection() {
        isDetecting = true;
        btnStartStop.setText("STOP");
        btnStartStop.setBackgroundTintList(ContextCompat.getColorStateList(this, android.R.color.holo_red_dark));
        tvStatus.setText("Détection active – Regardez la caméra frontale");
        yeuxFermesCompteur = 0;
        debutSomnolence = 0;
        startCamera();
    }

    private void stopDetection() {
        isDetecting = false;
        btnStartStop.setText("START");
        btnStartStop.setBackgroundTintList(ContextCompat.getColorStateList(this, android.R.color.holo_red_light));
        tvStatus.setText("Détection arrêtée");
        stopAlarme();
        try {
            ProcessCameraProvider.getInstance(this).get().unbindAll();
        } catch (Exception ignored) {}
    }

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = future.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());

                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();
                analysis.setAnalyzer(ContextCompat.getMainExecutor(this), this::analyserImage);

                CameraSelector cameraSelector = new CameraSelector.Builder()
                        .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                        .build();

                cameraProvider.unbindAll();
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, analysis);

            } catch (Exception e) {
                Toast.makeText(this, "Erreur caméra : " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    @SuppressLint("UnsafeOptInUsageError")
    private void analyserImage(ImageProxy imageProxy) {
        if (!isDetecting || imageProxy.getImage() == null) {
            imageProxy.close();
            return;
        }

        // Correction rotation caméra frontale (effet miroir)
        int rotation = imageProxy.getImageInfo().getRotationDegrees();
        InputImage image = InputImage.fromMediaImage(imageProxy.getImage(), rotation);

        FaceDetection.getClient(new FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                        .build())
                .process(image)
                .addOnSuccessListener(faces -> {
                    if (!faces.isEmpty()) {
                        traiterVisage(faces.get(0));
                    } else {
                        runOnUiThread(() -> tvStatus.setText("Aucun visage détecté"));
                        yeuxFermesCompteur = 0;
                        stopAlarme();
                    }
                    imageProxy.close();
                })
                .addOnFailureListener(e -> imageProxy.close());
    }

    private void traiterVisage(Face face) {
        Float pG = face.getLeftEyeOpenProbability();
        Float pD = face.getRightEyeOpenProbability();

        if (pG == null || pD == null) return;

        double proba = (pG + pD) / 2.0;
        runOnUiThread(() -> tvStatus.setText(String.format(Locale.FRENCH, "Yeux ouverts : %.0f%%", proba * 100)));

        // Seuil recommandé par Google : < 0.5 = yeux probablement fermés
        if (proba < 0.5) {
            if (debutSomnolence == 0) debutSomnolence = System.currentTimeMillis();
            yeuxFermesCompteur++;
            if (yeuxFermesCompteur >= FRAMES_AVANT_ALARME) {
                declencherAlarme();
            }
        } else {
            if (debutSomnolence != 0) {
                long duree = (System.currentTimeMillis() - debutSomnolence) / 1000;
                sauvegarderAlerte(duree);
                debutSomnolence = 0;
            }
            yeuxFermesCompteur = 0;
            stopAlarme();
        }
    }

    private void declencherAlarme() {
        if (mediaPlayer != null && !mediaPlayer.isPlaying()) {
            mediaPlayer.start();
            if (vibrator != null && vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 500, 200, 500}, 0));
            }
            runOnUiThread(() -> {
                tvStatus.setText("RÉVEILLEZ-VOUS !!!");
                tvStatus.setTextColor(getColor(android.R.color.holo_red_dark));
            });
        }
    }

    private void stopAlarme() {
        if (mediaPlayer != null && mediaPlayer.isPlaying()) mediaPlayer.pause();
        if (vibrator != null) vibrator.cancel();
        runOnUiThread(() -> tvStatus.setTextColor(getColor(android.R.color.holo_green_light)));
    }

    private void sauvegarderAlerte(long dureeSecondes) {
        String maintenant = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.FRENCH).format(new Date());
        dbHelper.ajouterAlerte(maintenant, (int) dureeSecondes);
        runOnUiThread(this::mettreAJourCompteur);
    }

    private void mettreAJourCompteur() {
        int total = dbHelper.getNombreAlertes();
        tvCompteur.setText("Alertes totales : " + total);
    }

    private void montrerHistoriqueEtPDF() {
        List<String> alertes = dbHelper.getToutesLesAlertes();
        if (alertes.isEmpty()) {
            Toast.makeText(this, "Aucune alerte enregistrée", Toast.LENGTH_LONG).show();
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (String a : alertes) sb.append(a).append("\n");

        new AlertDialog.Builder(this)
                .setTitle("Historique des épisodes de somnolence")
                .setMessage(sb.toString())
                .setPositiveButton("Exporter en PDF", (d, w) -> creerEtPartagerPDF(alertes))
                .setNegativeButton("Fermer", null)
                .show();
    }

    // PDF 100% compatible Android 10 → 14
    private void creerEtPartagerPDF(List<String> alertes) {
        PdfDocument document = new PdfDocument();
        PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(595, 842, 1).create();
        PdfDocument.Page page = document.startPage(pageInfo);
        Canvas canvas = page.getCanvas();
        Paint paint = new Paint();
        paint.setTextSize(22);
        canvas.drawText("SafeDrive TN – Rapport de somnolence", 40, 60, paint);
        paint.setTextSize(16);
        canvas.drawText("Généré le " + new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRENCH).format(new Date()), 40, 100, paint);

        int y = 160;
        for (String ligne : alertes) {
            canvas.drawText(ligne, 40, y, paint);
            y += 35;
            if (y > 780) {
                document.finishPage(page);
                page = document.startPage(pageInfo);
                canvas = page.getCanvas();
                y = 80;
            }
        }
        document.finishPage(page);

        try {
            // Dossier accessible SANS permission sur tous les Android récents
            File dossier = new File(getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "SafeDriveTN");
            dossier.mkdirs();
            File fichier = new File(dossier, "Rapport_Somnolence_" + System.currentTimeMillis() + ".pdf");
            document.writeTo(new FileOutputStream(fichier));
            document.close();

            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", fichier);

            Intent partage = new Intent(Intent.ACTION_SEND);
            partage.setType("application/pdf");
            partage.putExtra(Intent.EXTRA_STREAM, uri);
            partage.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            startActivity(Intent.createChooser(partage, "Partager le rapport PDF"));
            Toast.makeText(this, "PDF sauvegardé dans Documents/SafeDriveTN", Toast.LENGTH_LONG).show();

        } catch (Exception e) {
            Toast.makeText(this, "Erreur PDF : " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mediaPlayer != null) {
            mediaPlayer.release();
            mediaPlayer = null;
        }
    }
}