package com.roadprints.capture;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class TimelineReleaseHistoryTest {
    private View find(View root,String value) {
        if(root instanceof TextView label && value.contentEquals(label.getText())) return label;
        if(root instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) {
            View match=find(group.getChildAt(i),value);
            if(match!=null) return match;
        }
        return null;
    }

    @Test public void installedBuildAndEarlierNotesAreAvailableOffline() throws Exception {
        var releases=ReleaseNotes.load(RuntimeEnvironment.getApplication());
        assertEquals(BuildConfig.VERSION_CODE,releases.get(0).versionCode);
        assertEquals(BuildConfig.VERSION_NAME,releases.get(0).versionName);
        assertTrue(releases.size()>=92);
        int prior=Integer.MAX_VALUE;
        for(var release:releases) {
            assertTrue(release.versionCode<prior);
            assertFalse(release.changes.isEmpty());
            prior=release.versionCode;
        }
        for(int code:new int[]{310,311,315,333,343,347,352,353})
            assertTrue(releases.stream().anyMatch(r->r.versionCode==code));
    }

    @Test public void utilitiesAndHistoryDisplayTheInstalledVersionAndBuild() {
        String expected="Version "+BuildConfig.VERSION_NAME+" · Build "+BuildConfig.VERSION_CODE;
        try(var utilities=Robolectric.buildActivity(UtilitiesActivity.class).setup();
            var page=Robolectric.buildActivity(WhatsNewActivity.class).setup()) {
            assertNotNull(find(utilities.get().getWindow().getDecorView(),expected));
            var root=page.get().getWindow().getDecorView();
            assertNotNull(find(root,expected));
            assertNotNull(find(root,"Release "+BuildConfig.VERSION_NAME+" · Build "+BuildConfig.VERSION_CODE));
            var more=find(root,"Show earlier releases");
            assertNotNull(more);
            for(int i=0;i<30 && more.getVisibility()==View.VISIBLE;i++) more.performClick();
            assertEquals(View.GONE,more.getVisibility());
            assertNotNull(find(root,"Release 0.25.264 · Build 310"));
            assertNotNull(find(root,"Contact Roadprints"));
        }
    }
}
