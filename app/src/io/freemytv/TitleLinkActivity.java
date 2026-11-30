package io.freemytv;

import android.app.Activity;
import android.app.SearchManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * The way into Explore from outside, with no window of its own: freemytv://title/<movie|tv>/<id> opens a title's page,
 * freemytv://search?q=<words> and android.intent.action.SEARCH search for it (opening the title when one result is
 * clearly it). Exported, so anything may send it: only Links' exact forms pass, and ExploreActivity itself stays
 * unexported and checks its extras again.
 */
public final class TitleLinkActivity extends Activity {
    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Intent out = forward(getIntent());
            if (out != null) {
                startActivity(out.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                overridePendingTransition(0, 0);
            }
        } catch (RuntimeException e) {   // a malformed intent, or Explore can't start: nothing opens
            Safe.log("link", e);
        }
        finish();
    }

    private Intent forward(Intent in) {
        if (in == null) return null;
        String action = in.getAction();
        if (Intent.ACTION_SEARCH.equals(action)) {
            String q = Links.query(in.getStringExtra(SearchManager.QUERY));
            return q == null ? null : ExploreActivity.searchFor(this, q);
        }
        if (!Intent.ACTION_VIEW.equals(action)) return null;
        Uri data = in.getData();
        String uri = data == null ? null : data.toString();
        String target = Links.target(uri);
        if (target != null) return ExploreActivity.intentFor(this, target);
        String q = Links.searchQuery(uri);
        return q == null ? null : ExploreActivity.searchFor(this, q);
    }
}
