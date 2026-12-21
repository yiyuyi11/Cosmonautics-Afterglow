package dev.afterglowbliss;

import com.mojang.logging.LogUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

/** Optional ApricityUI binding. All calls stay on the client thread, and the
 * same document is retained while the pilot changes dimension. */
@EventBusSubscriber(modid="afterglow_bliss",value=Dist.CLIENT)
public final class NavigationPanel {
    /** The phase line. Java picks the #mode class from this, never from the displayed text.
     * SYNC is written only by the crossing hold in dismiss(). */
    enum Mode {
        NORMAL("normal"),APPROACH("approach"),SYNC("sync");
        private final String css;
        Mode(String css){this.css=css;}
        String text(){return NavText.tr("mode."+css);}
    }
    private static final String PATH="afterglow/flight.html";
    // Nodes from telemetry on are optional, so resource packs made for older pages keep working.
    private static final String[] IDS={"mode","world","x","z","bearing","target","delta","telemetry","key","hint"};
    private static final int OPTIONAL=7;
    private static final Object[] nodes=new Object[IDS.length];
    private static final String[] last=new String[IDS.length];
    /** The panel's box in GUI pixels from the last committed layout. Empty while hidden. */
    static final int[] box=new int[4];
    /** How long a dimension crossing keeps the frozen panel up before it leaves. */
    private static final long HOLD=1_600_000_000L;
    private static Method create,find,active,refreshed,text,css,style,dirty,remove,persist,bounds,viewport,scale;
    private static Field rx,ry,rw,rh;
    private static Object document,panel,details,meter;
    private static Mode shownMode;
    private static String lockShown,meterShown;
    private static boolean disabled,visible,persistent;
    private static long next,exitAt,pausedAt,holdAt,generation;
    private static void bind() throws ReflectiveOperationException {
        Class<?> doc=Class.forName("com.sighs.apricityui.init.Document");
        Class<?> el=Class.forName("com.sighs.apricityui.init.Element");
        active=doc.getMethod("isActive");
        refreshed=doc.getMethod("getRefreshGeneration");
        create=doc.getMethod("create",String.class);
        remove=doc.getMethod("remove");
        persist=doc.getMethod("setReloadPersistent",boolean.class);
        find=doc.getMethod("getElementById",String.class);
        viewport=doc.getMethod("getViewport");
        scale=viewport.getReturnType().getMethod("renderScale");
        text=el.getMethod("setTextContent",String.class);
        css=el.getMethod("setClassName",String.class);
        style=el.getMethod("setInlineStyleCssText",String.class);
        bounds=el.getMethod("getBoundingClientRect");
        Class<?> rect=bounds.getReturnType();
        rx=rect.getField("x");ry=rect.getField("y");rw=rect.getField("width");rh=rect.getField("height");
        dirty=doc.getMethod("markDirty",int.class);
    }
    private static Object node(String id) throws ReflectiveOperationException {
        var obj=find.invoke(document,id);
        if(obj==null)throw new IllegalStateException("Missing navigation element "+id);
        return obj;
    }
    /** (Re)read the nodes. AUI's reload rebuilds the DOM from the template, so the panel starts hidden. */
    private static void attach() throws ReflectiveOperationException {
        panel=node("flight");details=node("lock");meter=find.invoke(document,"meter");
        for(int i=0;i<IDS.length;i++)nodes[i]=i>=OPTIONAL?find.invoke(document,IDS[i]):node(IDS[i]);
        Arrays.fill(last,null);Arrays.fill(box,0);shownMode=null;lockShown="lock off";meterShown=null;visible=false;exitAt=next=holdAt=0;
        generation=(long)refreshed.invoke(document);
    }
    private static void close(){
        if(document!=null)try{remove.invoke(document);}catch(ReflectiveOperationException|RuntimeException ignored){}
        exitAt=pausedAt=holdAt=0;document=panel=details=meter=null;shownMode=null;lockShown=meterShown=null;visible=persistent=false;
        Arrays.fill(nodes,null);Arrays.fill(last,null);Arrays.fill(box,0);next=0;
    }
    private static void disable(Throwable problem){
        close();disabled=true;
        LogUtils.getLogger().warn("Afterglow using native navigation panel",problem);
    }
    /** GUI-pixel box of the panel. Reads the layout AUI already committed for the last frame. */
    private static void measure() throws ReflectiveOperationException {
        Object r=bounds.invoke(panel);
        float k=(float)scale.invoke(viewport.invoke(document));
        double x=rx.getDouble(r),y=ry.getDouble(r);
        box[0]=(int)Math.floor(x*k);box[1]=(int)Math.floor(y*k);
        box[2]=(int)Math.ceil((x+rw.getDouble(r))*k);box[3]=(int)Math.ceil((y+rh.getDouble(r))*k);
    }
    /** No navigation data this frame. A dimension crossing (handoff) first holds the frozen readouts in the
     * SYNC phase for up to HOLD, so the transfer reads as a state instead of a vanishing panel. */
    static void dismiss(boolean handoff){
        if(!visible)return;
        long now=System.nanoTime();
        if(exitAt!=0){if(now>=exitAt)off();return;}
        try{
            if(handoff && holdAt==0){
                holdAt=now;
                css.invoke(panel,"flight sync");
                css.invoke(nodes[0],Mode.SYNC.css);shownMode=Mode.SYNC;
                last[0]=Mode.SYNC.text();text.invoke(nodes[0],last[0]);
                dirty.invoke(document,7);
                return;
            }
            if(holdAt!=0 && now-holdAt<HOLD)return;
            css.invoke(panel,"flight leaving");
            dirty.invoke(document,7);
            exitAt=now+300_000_000L;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){disable(e);}
    }
    /** A screen, F1, F3 or the hud toggle hides the panel. Resuming within 3 s of the last hide skips the intro. */
    static void hide(){
        if(visible || pausedAt!=0)pausedAt=System.nanoTime();
        off();
    }
    private static void off(){
        exitAt=holdAt=0;
        if(!visible)return;
        try{css.invoke(panel,"flight off");dirty.invoke(document,7);visible=false;next=0;Arrays.fill(box,0);}
        catch(ReflectiveOperationException|RuntimeException|LinkageError e){disable(e);}
    }
    // F3+T: drop both pages. They are created again from AUI's templates on the next frame.
    @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent e){
        e.registerReloadListener((ResourceManagerReloadListener)resources->{close();AtlasType.close();});
    }
    @SubscribeEvent public static void leave(ClientPlayerNetworkEvent.LoggingOut event){close();disabled=false;}
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        var mc=Minecraft.getInstance();
        if(mc.level==null || (mc.screen!=null && !(mc.screen instanceof ChatScreen)) || mc.options.hideGui
                || mc.getDebugOverlay().showDebugScreen())hide();
    }
    /** grade is "", "capture" or "far" and becomes a class on #lock. closeness is the 0..1 meter fill, negative for none. */
    static boolean show(Mode mode,String world,String x,String z,String bearing,String target,String delta,String instruments,
            String grade,double closeness){
        if(disabled || !ModList.get().isLoaded("apricityui"))return false;
        long now=System.nanoTime();
        if(exitAt!=0){visible=false;exitAt=0;}
        try{
            // AUI draws only persistent overlays over a vanilla screen. Chat is the one screen that keeps the panel.
            boolean chat=Minecraft.getInstance().screen instanceof ChatScreen;
            if(document!=null && persistent!=chat){persist.invoke(document,chat);persistent=chat;}
            if(now<next && visible && holdAt==0)return true;
            if(create==null)bind();
            if(document==null || !Boolean.TRUE.equals(active.invoke(document))){
                close();
                document=create.invoke(null,PATH);
                if(document==null)throw new IllegalStateException("AUI flight template unavailable");
                attach();
                LogUtils.getLogger().info("Afterglow ApricityUI navigation ready");
            }else if((long)refreshed.invoke(document)!=generation)attach();
            if(visible)measure();
            boolean changed=!visible;
            if(!visible){css.invoke(panel,pausedAt!=0 && now-pausedAt<3_000_000_000L?"flight":"flight open");visible=true;pausedAt=0;}
            else if(holdAt!=0){css.invoke(panel,"flight");changed=true;}
            holdAt=0;
            String lock=target.isEmpty()?"lock off":grade.isEmpty()?"lock":"lock "+grade;
            if(!lock.equals(lockShown)){css.invoke(details,lock);lockShown=lock;changed=true;}
            if(mode!=shownMode){css.invoke(nodes[0],mode.css);shownMode=mode;changed=true;}
            // The empty-lock hint names the atlas key as currently bound.
            String[] values={mode.text(),world,x,z,bearing,target,delta,instruments,PlanetAtlas.keyName(),NavText.tr("hud.no_beacon")};
            for(int i=0;i<values.length;i++)if(nodes[i]!=null && !values[i].equals(last[i])){
                text.invoke(nodes[i],values[i]);last[i]=values[i];changed=true;
            }
            // Whole tenths of a percent, so drift between updates does not restyle the meter every time.
            String fill=String.format(Locale.ROOT,"width:%.1f%%;",100*Math.max(0,Math.min(1,closeness)));
            if(meter!=null && !fill.equals(meterShown)){style.invoke(meter,fill);meterShown=fill;changed=true;}
            if(changed)dirty.invoke(document,7);
            next=now+90_000_000L;
            return true;
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){
            disable(e);return false;
        }
    }
}
