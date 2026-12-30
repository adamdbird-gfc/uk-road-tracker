package com.roadprints.capture;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;
/** One scrollable map key and control surface, without consuming map header space. */
final class MapLegendPanel {
    static AlertDialog show(Activity activity,boolean townMap,Runnable changed){
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        body.addView(text(activity,"ROADPRINTS LINES",14,0xFF67D5CC,true));
        LinearLayout lines=new LinearLayout(activity);lines.setOrientation(LinearLayout.VERTICAL);lines.setTag("map_legend_lines");
        lines.setPadding(dp(activity,10),dp(activity,8),dp(activity,10),dp(activity,8));
        GradientDrawable background=new GradientDrawable();background.setColor(Color.WHITE);background.setCornerRadius(dp(activity,12));lines.setBackground(background);
        LinearLayout.LayoutParams lineParams=new LinearLayout.LayoutParams(-1,-2);lineParams.topMargin=dp(activity,4);lineParams.bottomMargin=dp(activity,10);body.addView(lines,lineParams);
        for(MapLayerPreferences.Layer layer:MapLayerPreferences.Layer.values()){
            if(layer==MapLayerPreferences.Layer.BOUNDARIES&&!townMap)continue;
            if(layer==MapLayerPreferences.Layer.RAIL&&townMap)continue;
            LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(activity,4),0,dp(activity,4));
            LinearLayout.LayoutParams sampleParams=new LinearLayout.LayoutParams(dp(activity,40),dp(activity,48));sampleParams.rightMargin=dp(activity,6);
            row.addView(new Sample(activity,layer.color,null,layer==MapLayerPreferences.Layer.BOUNDARIES),sampleParams);
            LinearLayout labels=new LinearLayout(activity);labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(text(activity,layer.label,15,0xFF0B1C50,true));labels.addView(text(activity,layer.detail,12,0xFF43516A,false));
            row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
            Switch toggle=new Switch(activity);toggle.setTag("map_layer:"+layer.name());toggle.setMinHeight(dp(activity,48));
            toggle.setContentDescription("Show "+layer.label);toggle.setChecked(MapLayerPreferences.visible(activity,layer));
            int[][] states={{android.R.attr.state_checked},{}};
            toggle.setTrackTintList(new ColorStateList(states,new int[]{0xFF0B1C50,0xFF71809A}));
            toggle.setThumbTintList(new ColorStateList(states,new int[]{0xFFF7C450,0xFFE1E6ED}));
            LinearLayout control=new LinearLayout(activity);control.setOrientation(LinearLayout.VERTICAL);control.setGravity(Gravity.CENTER);
            control.addView(toggle,new LinearLayout.LayoutParams(-2,dp(activity,48)));
            TextView state=text(activity,toggle.isChecked()?"On":"Off",12,0xFF0B1C50,true);state.setTag("map_layer_state:"+layer.name());state.setGravity(Gravity.CENTER);state.setPadding(0,0,0,dp(activity,4));
            state.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);control.addView(state,new LinearLayout.LayoutParams(-1,-2));
            toggle.setOnCheckedChangeListener((button,on)->{state.setText(on?"On":"Off");MapLayerPreferences.set(activity,layer,on);changed.run();});
            row.addView(control,new LinearLayout.LayoutParams(dp(activity,60),-2));lines.addView(row);
        }
        if (!townMap) {
            LinearLayout coverage = new LinearLayout(activity);
            coverage.setGravity(Gravity.CENTER_VERTICAL);
            coverage.addView(new Sample(activity, MapLayerPreferences.LOCAL_ROAD_COLOR, null, false),
                    new LinearLayout.LayoutParams(dp(activity, 40), dp(activity, 36)));
            coverage.addView(text(activity, "Travelled minor roads and B-roads. Tap a line to see journeys.",
                    12, 0xFF43516A, false), new LinearLayout.LayoutParams(0, -2, 1));
            lines.addView(coverage);
        }
        body.addView(text(activity,"These colours describe Roadprints overlays. Recorded travel can overlap the coloured coverage lines. The background map uses its own colours.",12,0xFFB9C5D8,false));
        if(!townMap){
            body.addView(text(activity,"COLLECTIONS ON THE MAP",14,0xFF67D5CC,true));
            RadioGroup group=new RadioGroup(activity);String selected=CollectionAccessStore.selected(activity);
            java.util.List<String> ids=new java.util.ArrayList<>();ids.add(CollectionAccessStore.NONE);ids.addAll(CollectionAccessStore.installed(activity));if(NcnProgressStore.enabled(activity))ids.add(CollectionAccessStore.NCN);
            for(String id:ids){
                RadioButton option=new RadioButton(activity);option.setId(View.generateViewId());option.setText(CollectionAccessStore.NONE.equals(id)?"No collection":CollectionAccessStore.name(id));
                option.setTextColor(Color.WHITE);option.setMinHeight(dp(activity,48));option.setTag("map_collection:"+id);
                option.setButtonTintList(ColorStateList.valueOf(0xFF67D5CC));group.addView(option);if(id.equals(selected))group.check(option.getId());
                option.setOnClickListener(v->{CollectionAccessStore.select(activity,id);
                    View nc=body.findViewWithTag("ncn_map_controls");
                    if(nc!=null)nc.setVisibility(CollectionAccessStore.NCN.equals(id)?View.VISIBLE:View.GONE);
                    changed.run();});
            }body.addView(group);
            if(NcnProgressStore.enabled(activity)){
                LinearLayout ncn=new LinearLayout(activity);ncn.setOrientation(LinearLayout.VERTICAL);
                ncn.setTag("ncn_map_controls");
                ncn.setVisibility(CollectionAccessStore.NCN.equals(selected)?View.VISIBLE:View.GONE);
                ncn.addView(text(activity,"NCN: Purple completed · Solid orange verified-open remaining",14,0xFFCFB5F2,true));
                RadioGroup activities=new RadioGroup(activity);
                for(String m:new String[]{"combined","cycling","on_foot"}){RadioButton choice=new RadioButton(activity);choice.setId(View.generateViewId());choice.setText(NcnProgressUi.label(m));choice.setTextColor(Color.WHITE);choice.setMinHeight(dp(activity,48));choice.setButtonTintList(ColorStateList.valueOf(0xFF67D5CC));activities.addView(choice);if(m.equals(NcnProgressStore.mode(activity)))activities.check(choice.getId());choice.setOnClickListener(v->{NcnProgressStore.mode(activity,m);changed.run();});}ncn.addView(activities);
                body.addView(ncn);
            }
            if(RailStationProgress.installed(activity)) {
                TextView rail=text(activity,"UK Rail Network  ›",15,0xFFF7C450,true);
                rail.setMinHeight(dp(activity,48));
                rail.setGravity(Gravity.CENTER_VERTICAL);
                rail.setOnClickListener(v->RailExplorerDialog.openMap(activity));
                body.addView(rail);
            }
            TextView manage=text(activity,"Manage collections",15,0xFFF7C450,true);manage.setMinHeight(dp(activity,48));manage.setGravity(Gravity.CENTER_VERTICAL);
            manage.setOnClickListener(v->activity.startActivity(new Intent(activity,CollectionsActivity.class)));body.addView(manage);
            body.addView(text(activity,"COLLECTION PINS",14,0xFF67D5CC,true));
            LinearLayout pins=new LinearLayout(activity);
            pins.setOrientation(LinearLayout.VERTICAL);
            pins.setTag("map_collection_pins");
            body.addView(pins);
            if(MilepostCatalogue.READY){
                milepostPin(activity,pins,false,"Undiscovered Milepost");
                milepostPin(activity,pins,true,"Discovered Milepost");
            }
            for(VenueCollection.Definition collection:VenueCollection.all()){
                String symbol=collection.pinLabel.isEmpty()?"•":collection.pinLabel;
                pin(activity,pins,collection.shortName+" · not visited",collection.pinColor,symbol);
                pin(activity,pins,collection.shortName+" · visited",0xFFF7C450,symbol);
            }
            pin(activity,pins,"Numbered cluster · nearby venues",0xFF238F89,"3");
            body.addView(text(activity,"Gold marks a visited venue. A gold cluster contains at least one visited venue. Tap a cluster to zoom or choose a venue.",12,0xFFB9C5D8,false));
        }
        return RoadprintsDialog.show(activity,"Legend & map layers","Changes affect this map's display only.",body,null,null,null,null);
    }
    private static void milepostPin(Activity a,LinearLayout parent,boolean discovered,String label){
        View sample=new View(a){
            private final MilepostMapOverlay.MarkerArt art=new MilepostMapOverlay.MarkerArt(a.getResources().getDisplayMetrics().density);
            @Override protected void onDraw(Canvas canvas){art.draw(canvas,getWidth()/2f,getHeight()/2f,discovered);}
        };
        sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        pin(a,parent,label,sample);
    }
    private static void pin(Activity a,LinearLayout parent,String label,int color,String symbol){
        pin(a,parent,label,new Sample(a,color,symbol,false));
    }
    private static void pin(Activity a,LinearLayout parent,String label,View sample){
        LinearLayout row=new LinearLayout(a);row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(sample,new LinearLayout.LayoutParams(dp(a,62),dp(a,48)));
        row.addView(text(a,label,14,Color.WHITE,false),new LinearLayout.LayoutParams(0,-2,1));parent.addView(row);
    }
    private static TextView text(Context c,String label,int size,int color,boolean bold){TextView v=new TextView(c);v.setText(label);v.setTextSize(size);v.setTextColor(color);v.setPadding(dp(c,4),dp(c,6),dp(c,4),dp(c,6));if(bold)v.setTypeface(null,Typeface.BOLD);return v;}
    private static int dp(Context c,int value){return Math.round(value*c.getResources().getDisplayMetrics().density);}
    static final class Sample extends View {
        private final int color;private final String symbol;private final boolean outline;private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        Sample(Context c,int color,String symbol,boolean outline){super(c);this.color=color;this.symbol=symbol;this.outline=outline;setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onDraw(Canvas canvas){
            float x=getWidth()/2f,y=getHeight()/2f;paint.setStyle(Paint.Style.FILL);
            if(symbol==null){
                float inset=dp(getContext(),6),lineInset=dp(getContext(),10),halfHeight=dp(getContext(),7);
                paint.setColor(0xFFEFF6FA);canvas.drawRoundRect(inset,y-halfHeight,getWidth()-inset,y+halfHeight,dp(getContext(),3),dp(getContext(),3),paint);
                paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(getContext(),4));paint.setStrokeCap(Paint.Cap.ROUND);
                if(outline){paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{8,6},0));canvas.drawRect(lineInset,y-dp(getContext(),9),getWidth()-lineInset,y+dp(getContext(),9),paint);paint.setPathEffect(null);}
                else canvas.drawLine(lineInset,y,getWidth()-lineInset,y,paint);
            }else{
                float radius=dp(getContext(),"3".equals(symbol)?14:10);paint.setColor(Color.WHITE);canvas.drawCircle(x,y,radius+dp(getContext(),2),paint);paint.setColor(color);canvas.drawCircle(x,y,radius,paint);
                paint.setColor(Color.WHITE);paint.setTextSize(dp(getContext(),10));paint.setTextAlign(Paint.Align.CENTER);paint.setTypeface(Typeface.DEFAULT_BOLD);
                if("•".equals(symbol))canvas.drawCircle(x,y,dp(getContext(),3),paint);else canvas.drawText(symbol,x,y-(paint.ascent()+paint.descent())/2,paint);
            }
        }
    }
}
