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
    private final DateTimeFormatter day=DateTimeFormatter.ofPattern("d MMM uuuu",Locale.UK).withZone(ZoneId.systemDefault());
    private RailExplorer data;
    private RailCollection routes;
    private RailStationOverlay overlay;
    private RoutePreviewView map;
    private ListView list;
    private LinearLayout browser;
    private final ArrayList<Entry> rows=new ArrayList<>();
    private String query="";
    private int mode;
    private boolean closed;
    private AlertDialog stationDialog;
    private EditText search;
    private Spinner filters;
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
        bar.addView(button("Close",this::dismiss));
        root.addView(bar);
        heading=label("Checking station history…",14,TEAL,true);
        root.addView(heading);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        loader.details(owner,snapshot->{
            if(closed) return;
            if(snapshot==null) { heading.setText("Couldn’t load stations. Close and reopen to retry."); return; }
            data=snapshot.explorer();
            routes=snapshot.routes();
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
        t.setBackgroundColor(PANEL);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setFocusable(true);
        t.setOnClickListener(v->action.run());
        return t;
    }
    private String date(Event event) { return day.format(event.when()); }

    private void ready() {
        LinearLayout tabs=new LinearLayout(owner);
        root.addView(tabs);
        heading.setVisibility(View.GONE);
        browser=column();
        root.addView(browser,new LinearLayout.LayoutParams(-1,0,1));
        tabs.addView(button("Stations",()->browse(false)),weight());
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
        browser.addView(search);
        filters=new Spinner(getContext());
        filters.setAdapter(new ArrayAdapter<>(getContext(),android.R.layout.simple_spinner_dropdown_item,
                new String[]{"All stations","Visited","Passed through","Undiscovered","Awaiting confirmation"}));
        browser.addView(filters);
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
                v.setText(e.title()+"\n"+e.status().label+(e.suggestions.isEmpty()?"":" · Check journey"));
                v.setTextColor(e.status()==Status.VISITED?GOLD:e.status()==Status.PASSED?TEAL:WHITE);
                return v;
            }
        });
        list.setOnItemClickListener((parent,v,i,id)->detail(rows.get(i)));
        browser.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        filters.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View v,int i,long id) { mode=i; filter(); }
            public void onNothingSelected(AdapterView<?> parent){}
        });
        if(review) { mode=4; filters.setSelection(mode); }
        filter();
    }

    private void filter() {
        rows.clear();
        for(Entry e:data.directory.values()) {
            if(mode==4?e.suggestions.isEmpty():mode!=0 && e.status().ordinal()!=mode-1) continue;
            if(!query.isEmpty() && !e.title().toLowerCase(Locale.UK).contains(query)) continue;
            rows.add(e);
        }
        resultInfo.setVisibility(list.getVisibility()==View.VISIBLE || rows.isEmpty()?View.VISIBLE:View.GONE);
        resultInfo.setText(rows.isEmpty()?"No stations match this search":rows.size()+" stations");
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
        browser.setVisibility(View.VISIBLE);
        if(showMap && map==null) {
            map=RoutePreviewView.overview(owner);
            map.setTrainOnly(true);
            map.setRailSections(routes.map.lines);
            if(routes.map.lines.isEmpty()) map.restoreCameraState(-2.5,54.4,5.5);
            else map.fitRoadGeometry(routes.map.lines);
            controls=new LinearLayout(owner);
            CheckBox remaining=new CheckBox(getContext());
            remaining.setText("Remaining track");
            controls.addView(remaining,weight());
            controls.addView(button(" − ",map::zoomOut));
            controls.addView(button(" + ",map::zoomIn));
            browser.addView(controls);
            key=label("",12,WHITE,false);
            browser.addView(key);
            browser.addView(map,new LinearLayout.LayoutParams(-1,0,1));
            overlay=new RailStationOverlay(map,data,worker,this::detail,s->key.setText(
                    "Gold · visited   Teal · passed   White · undiscovered"+(s.isEmpty()?"":"\n"+s)));
            map.stationOverlay=overlay;
            overlay.toggle(false);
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

    private void detail(Entry e) {
        ArrayList<Event> history=new ArrayList<>(e.visits);
        history.addAll(e.passes);
        history.addAll(e.suggestions);
        history.sort(Comparator.comparing(Event::when).reversed());
        String[] items=new String[history.size()];
        for(int i=0;i<items.length;i++) items[i]=date(history.get(i))+" · "+history.get(i).kind();
        String title=e.title()+"\n"+e.status().label;
        if(!e.visits.isEmpty()) title+="\nFirst "+date(e.visits.get(e.visits.size()-1))+" · Latest "+date(e.visits.get(0));
        stationDialog=new AlertDialog.Builder(getContext()).setTitle(title).setItems(items,(dialog,i)->{
            dismiss();
            owner.startActivity(new Intent(owner,JourneyListActivity.class).putExtra("service_journey_id",history.get(i).journey()));
        }).setNeutralButton("Locate",(dialog,i)->{ browse(true); focus(e); })
                .setNegativeButton("Close",null).show();
    }
}
