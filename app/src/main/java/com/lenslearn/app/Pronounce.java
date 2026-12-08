package com.lenslearn.app;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Listens once in the target language with the phone's speech recogniser. Use on the main thread. */
public final class Pronounce {
    public interface Callback {
        void onListening();
        void onHeard(List<String> candidates, float[] confidence);
        void onError(String hebrewMessage);
    }

    private SpeechRecognizer sr;

    public static boolean available(Context c) {
        return SpeechRecognizer.isRecognitionAvailable(c);
    }

    public void listen(Context c, String bcp, Callback cb) {
        stop();
        sr = SpeechRecognizer.createSpeechRecognizer(c);
        sr.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) { cb.onListening(); }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float rmsdB) { }
            @Override public void onBufferReceived(byte[] buffer) { }
            @Override public void onEndOfSpeech() { }
            @Override public void onPartialResults(Bundle partialResults) { }
            @Override public void onEvent(int eventType, Bundle params) { }

            @Override public void onResults(Bundle b) {
                ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                float[] conf = b.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES);
                if (list == null || list.isEmpty()) cb.onError("לא שמעתי מילה ברורה. נסו שוב, קרוב יותר לטלפון.");
                else cb.onHeard(list, conf);
            }

            @Override public void onError(int e) {
                String m;
                switch (e) {
                    case SpeechRecognizer.ERROR_NO_MATCH:
                    case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                        m = "לא שמעתי מילה ברורה. נסו שוב, קרוב יותר לטלפון ובמקום שקט."; break;
                    case SpeechRecognizer.ERROR_NETWORK:
                    case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                        m = "זיהוי הדיבור צריך חיבור לאינטרנט. בדקו את החיבור ונסו שוב."; break;
                    case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                        m = "אין הרשאה למיקרופון."; break;
                    case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                        m = "המיקרופון תפוס. נסו שוב בעוד רגע."; break;
                    case 12: // ERROR_LANGUAGE_NOT_SUPPORTED (API 31)
                    case 13: // ERROR_LANGUAGE_UNAVAILABLE (API 31)
                        m = "זיהוי דיבור בשפה הזו לא זמין בטלפון. אפשר להוריד אותו בהגדרות של Google > זיהוי דיבור."; break;
                    default:
                        m = "משהו השתבש בהקלטה. נסו שוב.";
                }
                cb.onError(m);
            }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, bcp);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, bcp);
        i.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, c.getPackageName());
        sr.startListening(i);
    }

    public void stop() {
        if (sr != null) {
            try { sr.destroy(); } catch (Exception ignored) { }
            sr = null;
        }
    }

    /** Offline fallback: does any candidate match the target word (ignoring case, accents, punctuation, article)? */
    public static boolean roughMatch(String target, List<String> candidates) {
        String t = norm(target);
        String core = t.contains(" ") ? t.substring(t.indexOf(' ') + 1) : t;
        for (String c : candidates) {
            String h = norm(c);
            if (h.isEmpty()) continue;
            if (h.equals(t) || h.equals(core) || h.endsWith(" " + core)) return true;
        }
        return false;
    }

    static String norm(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[\\p{P}\\p{S}]+", " ").trim().replaceAll("\\s+", " ");
    }
}
