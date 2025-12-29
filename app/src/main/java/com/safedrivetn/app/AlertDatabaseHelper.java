package com.safedrivetn.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

public class AlertDatabaseHelper extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "SafeDriveTN.db";
    private static final int DATABASE_VERSION = 1;
    private static final String TABLE_ALERTS = "alertes";
    private static final String COL_ID = "id";
    private static final String COL_DATE = "date_heure";
    private static final String COL_DUREE = "duree_secondes";

    public AlertDatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        String create = "CREATE TABLE " + TABLE_ALERTS + " (" +
                COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT," +
                COL_DATE + " TEXT," +
                COL_DUREE + " INTEGER)";
        db.execSQL(create);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_ALERTS);
        onCreate(db);
    }

    // Ajouter une alerte
    public void ajouterAlerte(String dateHeure, int dureeSecondes) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_DATE, dateHeure);
        values.put(COL_DUREE, dureeSecondes);
        db.insert(TABLE_ALERTS, null, values);
        db.close();
    }

    // Récupérer toutes les alertes
    public List<String> getToutesLesAlertes() {
        List<String> liste = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT " + COL_DATE + ", " + COL_DUREE + " FROM " + TABLE_ALERTS + " ORDER BY " + COL_ID + " DESC", null);

        if (cursor.moveToFirst()) {
            do {
                String ligne = cursor.getString(0) + "  →  " + cursor.getInt(1) + " sec";
                liste.add(ligne);
            } while (cursor.moveToNext());
        }
        cursor.close();
        db.close();
        return liste;
    }

    // Compter le nombre total d'alertes
    public int getNombreAlertes() {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_ALERTS, null);
        cursor.moveToFirst();
        int count = cursor.getInt(0);
        cursor.close();
        return count;
    }
}