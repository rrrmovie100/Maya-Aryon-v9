package com.maya.orionx;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.provider.MediaStore;
import android.text.SpannableString;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.effect.*;
import androidx.media3.transformer.*;
import com.google.common.collect.ImmutableList;
import java.io.File;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

class Editor {
    interface Done { void done(Uri result, String message); }

    static void run(Context c, Uri video, Uri music, int from, int to, boolean mute,
                    boolean reel, boolean gray, String text, Done done) {
        MediaItem.ClippingConfiguration.Builder clip = new MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(from * 1000L);
        if (to > from) clip.setEndPositionMs(to * 1000L);
        List<Effect> effects = new ArrayList<>();
        if (reel) effects.add(Presentation.createForWidthAndHeight(1080, 1920, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP));
        if (gray) effects.add(RgbFilter.createGrayscaleFilter());
        if (!text.isEmpty()) effects.add(new OverlayEffect(ImmutableList.of(
                TextOverlay.createStaticTextOverlay(new SpannableString(text)))));
        EditedMediaItem main = new EditedMediaItem.Builder(new MediaItem.Builder().setUri(video)
                .setClippingConfiguration(clip.build()).build())
                .setRemoveAudio(mute)
                .setEffects(new Effects(ImmutableList.of(), ImmutableList.copyOf(effects)))
                .build();
        List<EditedMediaItemSequence> tracks = new ArrayList<>();
        tracks.add(new EditedMediaItemSequence(ImmutableList.of(main)));
        if (music != null) tracks.add(new EditedMediaItemSequence(
                ImmutableList.of(new EditedMediaItem.Builder(MediaItem.fromUri(music)).setRemoveVideo(true).build()), true));
        File temp = new File(c.getCacheDir(), "edit.mp4");
        temp.delete();
        new Transformer.Builder(c).addListener(new Transformer.Listener() {
            @Override
            public void onCompleted(Composition composition, ExportResult export) {
                new Thread(() -> {
                    try {
                        ContentValues v = new ContentValues();
                        v.put(MediaStore.Video.Media.DISPLAY_NAME, "maya_" + System.currentTimeMillis() + ".mp4");
                        v.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                        Uri result = c.getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, v);
                        try (OutputStream out = c.getContentResolver().openOutputStream(result)) {
                            Files.copy(temp.toPath(), out);
                        }
                        done.done(result, "এডিট শেষ, Movies ফোল্ডারে সেভ হয়েছে।");
                    } catch (Exception e) { done.done(null, "সেভ হয়নি: " + e.getMessage()); }
                }).start();
            }

            @Override
            public void onError(Composition composition, ExportResult export, ExportException e) {
                done.done(null, "এডিট হয়নি: " + e.getMessage());
            }
        }).build().start(new Composition.Builder(tracks).build(), temp.getAbsolutePath());
    }
}
