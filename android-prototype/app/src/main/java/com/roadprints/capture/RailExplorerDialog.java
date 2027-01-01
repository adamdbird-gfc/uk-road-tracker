package com.roadprints.capture;

import android.app.*;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import static com.roadprints.capture.RailExplorer.*;

final class RailExplorerDialog extends Dialog {
    private static final int NAVY=0xff0b1c50, PANEL=0xff182f62, GOLD=0xfff7c450, TEAL=0xff67d5cc, WHITE=Color.WHITE;
    private final Activity owner;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LinearLayout root;
    private final TextView heading;
    private final DateTimeFormatter day=DateTimeFormatter.ofPattern("d MMM uuuu · HH:mm",Locale.UK).withZone(ZoneId.systemDefault());
    private RailExplorer data;
    
    private RailStationOverlay overlay;
    private RoutePreviewView map;
    private ListView list;
    private LinearLayout browser;
    private final ArrayList<Entry> rows=new ArrayList<>();
    private String query="";
    private int mode;
    private boolean closed;
    private long revision;
    private boolean changed;
    private AlertDialog stationDialog;
    private EditText search;
    private LinearLayout filters,tabs;
    private boolean startMap;
    private final String[] choices={"All stations","Visited","Passed through","Undiscovered","Awaiting confirmation"};
    static void openMap(Activity owner) {
        var dialog=new RailExplorerDialog(owner,false);
        dialog.startMap=true;
        dialog.show();
    }
    private TextView resultInfo;
    private LinearLayout controls;
    private TextView key;
    private final RailStationProgress loader=new RailStationProgress();
    private final boolean review;

    RailExplorerDialog(Activity owner,boolean review) {
        super(owner,android.R.style.Theme_Material_NoActionBar);
        this.owner=owner;
        this.review=review;
        root=column();
        root.setBackgroundColor(NAVY);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(dp(12)+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    dp(12)+i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        setContentView(root);
        LinearLayout bar=new LinearLayout(owner);
        bar.addView(label("Rail stations",22,WHITE,true),weight());
        bar.addView(RoadprintsDialog.closeControl(owner,this::dismiss));
        root.addView(bar);
        heading=label("Checking station history…",14,TEAL,true);
        root.addView(heading);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        loader.details(owner,snapshot->{
            if(closed) return;
            if(snapshot==null) { heading.setText("Couldn’t load stations. Close and reopen to retry."); return; }
            revision=snapshot.revision();
            data=snapshot.explorer();
            ready();
        });
    }

    @Override protected void onStop() {
        closed=true;
        loader.stop();
        if(stationDialog!=null) stationDialog.dismiss();
        if(overlay!=null) overlay.toggle(false);
        worker.shutdownNow();
        super.onStop();
    }

    private int dp(int n) { return Math.round(n*owner.getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout l=new LinearLayout(owner);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0,-2,1); }
    private TextView label(String s,int size,int color,boolean bold) {
        TextView t=new TextView(owner);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if(bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(8),dp(8),dp(8),dp(8));
        return t;
    }
    private TextView button(String s,Runnable action) {
        var t=label(s,15,GOLD,true);
        t.setBackground(surface(PANEL));
        t.setMinWidth(dp(48));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setFocusable(true);
        t.setOnClickListener(v->action.run());
        return t;
    }
    private String date(Event event) { return day.format(event.when()); }

    private android.graphics.drawable.GradientDrawable surface(int color) {
        var bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(16));
        return bg;
    }
    private void highlight(LinearLayout group,int selected) {
        for(int i=0;i<group.getChildCount();i++) {
            TextView v=(TextView)group.getChildAt(i);
            v.setSelected(i==selected);
            v.setTextColor(i==selected?NAVY:WHITE);
            v.setBackground(surface(i==selected?GOLD:0xff243e78));
        }
    }
    private void ready() {
        tabs=new LinearLayout(owner);
        root.addView(tabs);
        heading.setVisibility(View.GONE);
        browser=column();
        root.addView(browser,new LinearLayout.LayoutParams(-1,0,1));
        var left=weight();
        left.rightMargin=dp(6);
        tabs.addView(button("Stations",()->browse(false)),left);
        tabs.addView(button("Map",()->browse(true)),weight());
        search=new EditText(owner);
        search.setHint("Search station or code");
        search.setHintTextColor(0xffb9c5d8);
        search.setTextColor(WHITE);
        search.setSingleLine();
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s) { query=s.toString().trim().toLowerCase(Locale.UK); filter(); }
        });
        search.setBackground(surface(PANEL));
        search.setPadding(dp(14),dp(10),dp(14),dp(10));
        search.setMinHeight(dp(48));
        var box=new LinearLayout.LayoutParams(-1,-2);
        box.setMargins(0,dp(10),0,dp(8));
        browser.addView(search,box);
        var viewport=new HorizontalScrollView(owner);
        filters=new LinearLayout(owner);
        viewport.addView(filters);
        viewport.setHorizontalScrollBarEnabled(false);
        browser.addView(viewport);
        for(int i=0;i<choices.length;i++) {
            int index=i;
            var params=new LinearLayout.LayoutParams(-2,-2);
            params.rightMargin=dp(6);
            filters.addView(button(choices[i],()->{mode=index;filter();}),params);
        }
        if(review) {
            mode=4;
            viewport.post(()->viewport.fullScroll(View.FOCUS_RIGHT));
        }
        resultInfo=label("",13,TEAL,false);
        browser.addView(resultInfo);
        list=new ListView(owner);
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Object getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i,View old,ViewGroup parent) {
                Entry e=rows.get(i);
                TextView v=old instanceof TextView?(TextView)old:label("",16,WHITE,false);
                v.setBackground(surface(PANEL));
                v.setPadding(dp(14),dp(12),dp(14),dp(12));
                v.setText(e.title()+"\n"+e.status().label+(e.suggestions.isEmpty()?"":" · "+e.suggestions.size()+" to review"));
                v.setTextColor(e.status()==Status.VISITED?GOLD:e.status()==Status.PASSED?TEAL:WHITE);
                return v;
            }
        });
        list.setOnItemClickListener((parent,v,i,id)->detail(rows.get(i)));
        browser.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        list.setDivider(new android.graphics.drawable.ColorDrawable(NAVY));
        list.setDividerHeight(dp(7));
        browse(startMap);
        filter();
    }

    private void filter() {
        highlight(filters,mode);
        rows.clear();
        for(Entry e:data.directory.values()) {
            if(mode==4?e.suggestions.isEmpty():mode!=0 && e.status().ordinal()!=mode-1) continue;
            if(!query.isEmpty() && !e.title().toLowerCase(Locale.UK).contains(query)) continue;
            rows.add(e);
        }
        resultInfo.setVisibility(list.getVisibility()==View.VISIBLE || rows.isEmpty()?View.VISIBLE:View.GONE);
        int checks=0;
        for(var row:rows) checks+=row.suggestions.size();
        resultInfo.setText(rows.isEmpty()?"No stations match this search":
                rows.size()+(rows.size()==1?" station":" stations")+(mode==4?" · "+checks+" to review":""));
        ((BaseAdapter)list.getAdapter()).notifyDataSetChanged();
        list.setSelection(0);
        if(overlay!=null) {
            var priority=new ArrayList<>(rows);
            priority.sort(Comparator.comparing(Entry::status));
            overlay.filter(priority);
            if(rows.size()==1 && !query.isEmpty()) focus(rows.get(0));
        }
    }

    private void browse(boolean showMap) {
        highlight(tabs,showMap?1:0);
        if(showMap && map==null) {
            map=RoutePreviewView.overview(owner);
            map.setTrainOnly(true);
            map.setRailCollectionSections(data.travelled.lines);
            if(data.travelled.lines.isEmpty()) map.restoreCameraState(-2.5,54.4,5.5);
            else map.fitRoadGeometry(data.travelled.lines);
            controls=new LinearLayout(owner);
            CheckBox remaining=new CheckBox(getContext());
            remaining.setText("Remaining routes");
            remaining.setTextColor(WHITE);
            remaining.setChecked(true);
            remaining.setButtonTintList(android.content.res.ColorStateList.valueOf(TEAL));
            controls.addView(remaining,weight());
            var minus=button("−",map::zoomOut);
            minus.setContentDescription("Zoom out");
            var spacing=new LinearLayout.LayoutParams(-2,-2);
            spacing.rightMargin=dp(6);
            controls.addView(minus,spacing);
            var plus=button("+",map::zoomIn);
            plus.setContentDescription("Zoom in");
            controls.addView(plus);
            browser.addView(controls);
            key=label("",12,WHITE,false);
            browser.addView(key);
            browser.addView(map,new LinearLayout.LayoutParams(-1,0,1));
            overlay=new RailStationOverlay(map,data,worker,this::detail,s->key.setText(
                    "Green · explored routes and visited stations   Black · remaining"+
                    (data.travelled.limited?"\nSome explored routes could not be drawn":"")+
                    (s.isEmpty()?"":"\n"+s)));
            map.stationOverlay=overlay;
            overlay.toggle(true);
            remaining.setOnCheckedChangeListener((v,on)->overlay.toggle(on));
            filter();
        }
        list.setVisibility(showMap?View.GONE:View.VISIBLE);
        resultInfo.setVisibility(showMap && !rows.isEmpty()?View.GONE:View.VISIBLE);
        if(map!=null) {
            int state=showMap?View.VISIBLE:View.GONE;
            controls.setVisibility(state);
            key.setVisibility(state);
            map.setVisibility(state);
        }
    }

    private void focus(Entry e) { map.restoreCameraState(e.station.longitude,e.station.latitude,14); }

    // Keep edits bound to the original endpoint evidence. A changed archive or
    // a decision made elsewhere invalidates this sheet instead of overwriting it.
    private void actions(LinearLayout body,RailVisits.Candidate candidate,boolean credited) {
        var prefs=RailVisits.store(owner);
        String original=data.reviewedValues.get(candidate.key());
        var choices=new LinearLayout(owner);
        var receipt=label("",14,TEAL,true);
        var undo=button("Undo",()->{});
        var saved=new LinearLayout(owner);
        saved.addView(receipt,weight());
        saved.addView(undo);
        saved.setVisibility(View.GONE);
        for(boolean confirm:new boolean[]{true,false}) {
            if(credited && confirm) continue;
            var action=button(confirm?"Confirm":"Exclude",()->{
                if(revision!=JourneyStore.dataRevision(owner) ||
                        !Objects.equals(original,prefs.getString(candidate.key(),null)) ||
                        (!credited && RailVisits.confirmed(prefs,candidate)) || RailVisits.denied(prefs,candidate)) {
                    choices.setVisibility(View.GONE);
                    saved.setVisibility(View.VISIBLE);
                    receipt.setText("Journey changed. Reopen to review.");
                    undo.setVisibility(View.GONE);
                    changed=true;
                    return;
                }
                String decision=RailVisits.decision(original,candidate,confirm);
                prefs.edit().putString(candidate.key(),decision).apply();
                changed=true;
                choices.setVisibility(View.GONE);
                saved.setVisibility(View.VISIBLE);
                receipt.setText(confirm?"Visit confirmed":"Visit excluded");
                undo.setOnClickListener(view->{
                    if(revision!=JourneyStore.dataRevision(owner) ||
                            !decision.equals(prefs.getString(candidate.key(),null))) {
                        receipt.setText("Journey changed. Reopen to review.");
                        undo.setVisibility(View.GONE);
                        return;
                    }
                    prefs.edit().putString(candidate.key(),original).apply();
                    saved.setVisibility(View.GONE);
                    choices.setVisibility(View.VISIBLE);
                });
            });
            action.setBackground(surface(confirm?GOLD:0xff243e78));
            action.setTextColor(confirm?NAVY:WHITE);
            var params=weight();
            if(confirm) params.rightMargin=dp(6);
            choices.addView(action,params);
        }
        body.addView(choices);
        body.addView(saved);
    }

    private void detail(Entry e) {
        ArrayList<Event> history=new ArrayList<>(e.visits);
        history.addAll(e.passes);
        history.addAll(e.suggestions);
        history.sort(Comparator.comparing(Event::when).reversed());
        changed=false;
        var body=column();
        body.addView(label(e.status().label,16,TEAL,true));
        if(!e.visits.isEmpty()) body.addView(label("First visit · "+date(e.visits.get(e.visits.size()-1))+
                "\nLatest visit · "+date(e.visits.get(0)),14,WHITE,false));
        if(!e.suggestions.isEmpty()) body.addView(label("Confirm only if you boarded or got off here. Tap a date to view the journey.",14,WHITE,false));
        for(boolean pending:new boolean[]{true,false}) {
            boolean first=true;
            for(var event:history) {
                if(pending!=e.suggestions.contains(event)) continue;
                if(first) body.addView(label(pending?"Awaiting confirmation":"Journey history",15,TEAL,true));
                first=false;
                var row=button(date(event)+"  ›\n"+event.kind(),()->{
                    stationDialog.dismiss();
                    dismiss();
                    owner.startActivity(new Intent(owner,JourneyListActivity.class)
                            .putExtra("service_journey_id",event.journey()));
                });
                row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                var space=new LinearLayout.LayoutParams(-1,-2);
                space.topMargin=dp(6);
                body.addView(row,space);
                var candidate=(pending?data.pendingDecisions:data.creditedDecisions).get(event);
                if(candidate!=null) actions(body,candidate,!pending);
            }
        }
        stationDialog=RoadprintsDialog.show(owner,e.title(),"",body,"Locate on map",
                ()->{browse(true);focus(e);},null,null);
        stationDialog.setOnDismissListener(dialog->{
            if(!changed || closed) return;
            // Re-read once per batch, never run an archive scan per tap.
            browser.setVisibility(View.GONE);
            tabs.setVisibility(View.GONE);
            heading.setText("Updating station visits…");
            heading.setVisibility(View.VISIBLE);
            loader.details(owner,snapshot->{
                if(closed) return;
                if(snapshot==null) {
                    heading.setText("Visits saved. Reopen to refresh.");
                    return;
                }
                revision=snapshot.revision();
                data=snapshot.explorer();
                heading.setVisibility(View.GONE);
                tabs.setVisibility(View.VISIBLE);
                browser.setVisibility(View.VISIBLE);
                filter();
                if(overlay!=null) {
                    overlay.replace(data);
                    map.setRailCollectionSections(data.travelled.lines);
                }
            });
        });
    }
}
