package com.roadprints.capture;

import android.content.Context;
import android.os.*;
import android.webkit.*;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Offline computation only. No map UI, remote URLs, javascript interface or archive writes. */
final class R511Surface implements AutoCloseable {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final CompletableFuture<Boolean> ready = new CompletableFuture<>();
    private final AtomicBoolean invalid = new AtomicBoolean();
    private static final String ROOT = "https://offline.invalid/";
    private WebView view;
    R511Surface(Context context) {
        Context app=context.getApplicationContext();
        ui.post(() -> {
            try {
                view=new WebView(app);
                WebSettings s=view.getSettings();
                s.setAllowFileAccess(false);
                s.setAllowContentAccess(false);
                s.setDomStorageEnabled(false);
                s.setCacheMode(WebSettings.LOAD_NO_CACHE);
                s.setJavaScriptEnabled(true);
                view.setWebViewClient(new WebViewClient(){
                    @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){return true;}
                    @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest request) {
                        String path=request.getUrl().getPath();
                        if (request.getUrl().toString().startsWith(ROOT) && path!=null &&
                            path.matches("/[A-Za-z0-9_./-]+") && !path.contains("..")) {
                            try {
                                String mime=path.endsWith(".html")?"text/html":path.endsWith(".js")?"application/javascript":"application/octet-stream";
                                return new WebResourceResponse(mime,path.endsWith(".gz")?null:"UTF-8",app.getAssets().open("lab511"+path));
                            } catch(IOException ignored){}
                        }
                        return new WebResourceResponse("text/plain","UTF-8",404,"Unavailable",null,new ByteArrayInputStream(new byte[0]));
                    }
                    @Override public void onPageFinished(WebView v,String url){if(url.equals(ROOT+"index.html"))ready.complete(true);}
                    @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
                        invalid.set(true);ready.complete(false);v.destroy();view=null;return true;
                    }
                });
                view.loadUrl(ROOT+"index.html");
            } catch(Exception e){ready.completeExceptionally(e);}
        });
    }
    private String js(String script)throws Exception{
        CompletableFuture<String> result=new CompletableFuture<>();
        ui.post(()->{
            if(view==null||invalid.get()){result.completeExceptionally(new IOException("worker unavailable"));return;}
            view.evaluateJavascript(script,result::complete);
        });
        return result.get(15,TimeUnit.SECONDS);
    }
    synchronized JSONObject prepare(JSONObject journey,JSONObject context)throws Exception{
        if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("archive worker required");
        if(!"complete".equals(journey.optString("processing_status"))||!JourneyFilters.isFootMode(journey.optString("mode")))
            throw new IllegalArgumentException("foot surface only");
        if(!ready.get(30,TimeUnit.SECONDS))throw new IOException("offline engine unavailable");
        StringBuilder result=new StringBuilder();
        byte[] raw=new JSONArray().put(journey).put(context).toString().getBytes(StandardCharsets.UTF_8);
        if(raw.length>4*1024*1024)throw new IOException("defer oversized input");
        try {
            js("window.parts=[];void 0");
            for(int i=0;i<raw.length;i+=49152)
                js("parts.push('"+Base64.encodeToString(raw,i,Math.min(49152,raw.length-i),Base64.NO_WRAP)+"');void 0");
            if(!"true".equals(js("start()")))throw new IOException("worker missing");
            long until=SystemClock.elapsedRealtime()+45000;
            int n=0;
            while(n==0 && SystemClock.elapsedRealtime()<until){
                Thread.sleep(50);
                n=Integer.parseInt(js("window.count"));
            }
            if(n<=0||n>4*1024*1024)throw new IOException("deferred worker result "+n+" "+js("window.failure"));
            for(int i=0;i<n;i+=49152)
                result.append(new JSONTokener(js("answer.slice("+i+","+(i+49152)+")")).nextValue());
            js("window.answer='';void 0");
            return new JSONObject(result.toString());
        } catch(Exception e){close();throw e;}
    }
    public void close(){invalid.set(true);ui.post(()->{if(view!=null)view.destroy();view=null;});}
}
