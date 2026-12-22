package dev.afterglowbliss;

import dev.devce.rocketnautics.client.DeepSpaceHandler;
import dev.devce.rocketnautics.content.orbit.universe.CubePlanet;
import dev.devce.rocketnautics.shaded.hipparchus.geometry.euclidean.threed.Vector3D;
import java.util.*;
import com.google.gson.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import static java.lang.Math.*;

@EventBusSubscriber(modid="afterglow_bliss",value=Dist.CLIENT)
public final class PlanetAtlas extends Screen {
    private static final KeyMapping MAP=new KeyMapping("key.afterglow_bliss.atlas",78,"Afterglow");
    private static boolean requested;
    @SubscribeEvent public static void keys(RegisterKeyMappingsEvent e){e.register(MAP);}
    static void request(){requested=true;}
    /** The atlas key as HUD hints name it, or the command when the key is unbound. */
    static String keyName(){return MAP.isUnbound()?"/agmark map":MAP.getTranslatedKeyMessage().getString();}
    static void pollMap(){
        var mc=Minecraft.getInstance();
        while(MAP.consumeClick())requested=true;
        if(!requested)return;
        requested=false;
        if(mc.player!=null && mc.screen==null)mc.setScreen(new PlanetAtlas());
    }

    // AFTERGLOW palette: smoke and paper, one signal yellow for the current item and the primary action.
    private static final int GOLD=0xfffcea00, WHITE=0xfffafafa, GRAY=0xff8a8a8a, SOFT=0xffb3b3b3,
        INK=0xff141414, LINE=0xff383838, RAISED=0xff1f1f1f, MINT=0xff00d872;
    /** Orbits fill this share of the cached ring texture; the measured bezel takes the rim. */
    private static final double ORBIT=0.86;
    /** Two type layers: Space Grotesk for figures and ids, Archivo Expanded for English structure labels. */
    private static final int TECH=AtlasType.TECH,LABEL=AtlasType.LABEL;
    private record Node(CubePlanet body,String name,double distance,double phase,int color){
        boolean land(){return body.linkedDimension()!=null && body.linkedDimension().allowedTransfer().allowToDimension();}
        String dimension(){return body.linkedDimension()==null?"--":body.linkedDimension().key().location().toString();}
    }
    private final List<Node> nodes=new ArrayList<>();
    private long opened=System.nanoTime(),picked=opened;
    private int index,first,count,left,right,top,bottom,hover=-1;
    private boolean dossier,spread,trade;
    private int resourceRow,resourceTop,resourceGap;
    /** Projected body positions from the last radar frame, reused so labels can keep clear of them. */
    private int[] bodyX=new int[0],bodyY=new int[0];
    private final Map<String,Boolean> textures=new HashMap<>();
    private java.lang.reflect.Method feed,openTrade;
    private JsonObject chart=new JsonObject(),market;
    private boolean linked;
    private int until;
    private static String value(JsonObject o,String key,String fallback){
        return o!=null&&o.has(key)&&o.get(key).isJsonPrimitive()?o.get(key).getAsString():fallback;
    }
    private void sync(){
        if(!linked){
            linked=true;
            try{
                var bridge=Class.forName("dev.afterglow.ui.AtlasLink");
                feed=bridge.getMethod("snapshot");openTrade=bridge.getMethod("open",String.class);
            }catch(ReflectiveOperationException|LinkageError ignored){feed=null;}
        }
        if(feed==null)return;
        try{
            var view=(JsonObject)feed.invoke(null);
            chart=view.getAsJsonObject("chart");market=view.getAsJsonObject("market");
        }catch(ReflectiveOperationException|LinkageError failure){feed=null;market=null;}
    }
    private String key(Node n){return n.body.linkedDimension()==null?n.body.frame().getName():n.dimension();}
    private JsonObject spec(Node n){
        return chart.has("map")?chart.getAsJsonObject("map").getAsJsonObject(key(n)):null;
    }
    private String name(Node n){return value(spec(n),"name",n.name);}
    private int accent(Node n){
        String a=value(spec(n),"accent","");
        return a.matches("#[0-9A-Fa-f]{6}")?0xff000000|Integer.parseInt(a.substring(1),16):n.color;
    }
    private JsonArray goods(Node n){
        var meta=spec(n);return meta!=null&&meta.has("resources")?meta.getAsJsonArray("resources"):new JsonArray();
    }
    private void market(Node n){
        if(market==null||openTrade==null||goods(n).isEmpty())return;
        try{openTrade.invoke(null,value(goods(n).get(resourceRow).getAsJsonObject(),"item",""));}
        catch(ReflectiveOperationException error){com.mojang.logging.LogUtils.getLogger().warn("Cannot open market",error);}
    }
    private boolean image(GuiGraphics g,Node n,String prop,int x,int y,int w,int h){
        String path=value(spec(n),prop,"");if(path.isBlank())return false;
        var id=ResourceLocation.tryParse(path);
        if(id==null||!path.endsWith(".png")||!textures.computeIfAbsent(path,k->minecraft.getResourceManager().getResource(id).isPresent()))return false;
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(id,x,y,0,0,w,h,w,h);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();return true;
    }
    private long change;
    private net.minecraft.client.renderer.texture.DynamicTexture rings;
    private net.minecraft.resources.ResourceLocation ringId;
    private java.awt.image.BufferedImage canvas;
    private int ringSelection=-1,ringRadius=-1,ringPage=-1;
    private boolean ringSpread;
    // Tile sweep: 7·17 + 4·13 ms of stagger plus 128 ms per tile stays within 300 ms. The radar opens in 400 ms.
    private static final int SWEEP=300,OPEN=400;
    private static double elapsed(long start){return (System.nanoTime()-start)/1e6;}
    private static double unit(double t){return max(0,min(1,t));}
    /** Fast start, settled finish, no overshoot. For small marks. */
    private static double out(double t){double u=1-unit(t);return 1-u*u*u*u;}
    /** easeOutExpo, for plates and rows: almost all of the travel in the first third. */
    private static double expo(double t){double u=unit(t);return u>=1?1:1-pow(2,-10*u);}

    private PlanetAtlas(){
        super(NavText.message("atlas.title"));
        sync();load();
    }
    /** Build the body list. Retried every tick while the system data has not arrived. */
    private void load(){
        var u=DeepSpaceHandler.getUniverse();
        if(u==null)return;
        var sun=u.getPlanets().stream().filter(p->p.extras().star()).findFirst().orElse(null);
        var date=DeepSpaceHandler.getPredictedUniverseDate(0);
        for(var p:u.getPlanets()){
            if(!(p.radius()>0))continue;
            double dist=nodes.size()+1,angle=dist*2.4;
            if(sun!=null && date!=null){
                var pos=p.orekitFrame().getStaticTransformTo(sun.orekitFrame(),date).transformPosition(Vector3D.ZERO);
                dist=pos.getNorm();angle=atan2(pos.getZ(),pos.getX());
            }
            nodes.add(new Node(p,NavText.name(p),dist,angle,NavText.color(p)));
        }
        nodes.sort(Comparator.comparingDouble(Node::distance));
        double ax=0,ay=0;int total=0;
        for(Node n:nodes)if(n.distance>0){ax+=cos(n.phase);ay+=sin(n.phase);total++;}
        spread=total>2 && hypot(ax,ay)>0.8*total;
        for(int i=0;i<nodes.size();i++)if(nodes.get(i).dimension().equals("minecraft:overworld"))index=i;
        String focus=PlanetNames.focus();
        if(focus!=null && dev.devce.rocketnautics.api.orbit.DeepSpaceHelper.isDeepSpace())
            for(int i=0;i<nodes.size();i++)if(nodes.get(i).body.frame().getName().equals(focus))index=i;
        opened=picked=System.nanoTime();ringRadius=-1;
    }
    @Override public void tick(){if(nodes.isEmpty())load();if(++until%10==0)sync();}
    @Override public boolean isPauseScreen(){return false;}
    private void text(GuiGraphics g,String s,int x,int y,int c){AtlasType.add(s,x,y,c);}
    private void text(GuiGraphics g,String s,int x,int y,int c,int max){AtlasType.add(s,x,y,c,max);}
    private void text(GuiGraphics g,String s,int x,int y,int c,int max,int face){AtlasType.add(s,x,y,c,max,face);}
    /** Bodies are discs: one span per row, so translucent halos stay even. */
    private void dot(GuiGraphics g,int x,int y,int r,int c){
        if(r<2){g.fill(x-r,y-r,x+r+1,y+r+1,c);return;}
        double rr=(r+.5)*(r+.5);
        for(int dy=-r;dy<=r;dy++){int hw=(int)sqrt(rr-dy*dy);g.fill(x-hw,y+dy,x+hw+1,y+dy+1,c);}
    }
    private static int dim(int c,double k){
        return 0xff000000|(int)(((c>>16)&255)*k)<<16|(int)(((c>>8)&255)*k)<<8|(int)((c&255)*k);
    }
    /** A disc lit from direction (lx,ly): the hemisphere facing away from the star takes a darker shade. */
    private void body(GuiGraphics g,int x,int y,int r,int c,double lx,double ly){
        dot(g,x,y,r,c);
        double l=hypot(lx,ly);
        if(r<2 || l<1)return;
        lx/=l;ly/=l;
        int shade=dim(c,.5);
        double rr=(r+.5)*(r+.5);
        for(int dy=-r;dy<=r;dy++){
            int hw=(int)sqrt(rr-dy*dy),a=-hw,b=hw;
            double edge=-dy*ly/lx;
            if(abs(lx)<1e-3){if(dy*ly>=0)continue;}
            else if(lx>0)b=min(hw,(int)ceil(edge)-1);
            else a=max(-hw,(int)floor(edge)+1);
            if(b>=a)g.fill(x+a,y+dy,x+b+1,y+dy+1,shade);
        }
    }
    private void outline(GuiGraphics g,int x0,int y0,int x1,int y1,int c){
        g.fill(x0,y0,x1,y0+1,c);g.fill(x0,y1-1,x1,y1,c);g.fill(x0,y0+1,x0+1,y1-1,c);g.fill(x1-1,y0+1,x1,y1-1,c);
    }
    private void select(int i){
        resourceRow=0;
        if(nodes.isEmpty())return;
        int next=Math.floorMod(i,nodes.size());
        if(next!=index)picked=System.nanoTime();
        index=next;
    }
    private void flip(){trade=false;resourceRow=0;dossier=!dossier;change=System.nanoTime();}
    private void action(){
        if(nodes.isEmpty())return;
        if(!dossier){flip();return;}
        Node n=nodes.get(index);
        if(trade){market(n);return;}
        if(!n.land())return;
        // Prefill the current position or entry estimate when it is on that world.
        String at=EntryBeacon.here(n.body.linkedDimension().key().location());
        minecraft.setScreen(new ChatScreen("/agmark "+n.dimension()+" "+(at==null?"":at)));
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(dossier&&key==258&&!nodes.isEmpty()&&!goods(nodes.get(index)).isEmpty()){trade=!trade;change=System.nanoTime();return true;}
        if(dossier&&trade&&(key==264||key==265)&&!nodes.isEmpty()&&!goods(nodes.get(index)).isEmpty()){
            resourceRow=Math.floorMod(resourceRow+(key==264?1:-1),goods(nodes.get(index)).size());return true;
        }
        if(key==32 && !dossier){spread=!spread;return true;}
        if(key==256 && dossier){flip();return true;}
        if(key==257 || key==335){action();return true;}
        if(key>=262 && key<=265){select(index+(key==262 || key==264?1:-1));return true;}
        if(MAP.matches(key,scan)){onClose();return true;}
        return super.keyPressed(key,scan,mods);
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        if(dy!=0){if(trade)keyPressed(dy<0?264:265,0,0);else select(index+(dy<0?1:-1));}return true;
    }
    @Override public boolean mouseClicked(double x,double y,int b){
        if(b!=0)return false;
        if(dossier&&!nodes.isEmpty()&&x>=left&&x<right){
            if(y>=top+29&&y<top+49&&!goods(nodes.get(index)).isEmpty()){trade=x>=(left+right)/2;change=System.nanoTime();return true;}
            if(trade&&resourceGap>0&&y>=resourceTop&&y<resourceTop+goods(nodes.get(index)).size()*resourceGap){
                resourceRow=(int)(y-resourceTop)/resourceGap;return true;
            }
        }
        if(x>=right-52 && x<right && y>=top-28 && y<top){if(dossier)flip();else onClose();return true;}
        if(x>=left && x<right && y>=bottom-22 && y<=bottom){action();return true;}
        if(!dossier && hover>=0){if(index==hover)flip();else select(hover);return true;}
        return false;
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        right=width-16; left=right-min(227,width*2/5);top=height<265?35:43;bottom=height-27;
        hover=-1;
        double t=elapsed(opened);
        g.fillGradient(0,0,width,height,0xff141414,0xff09090a);
        if(!nodes.isEmpty()){
            Node target=nodes.get(index);
            if(image(g,target,"background",0,0,width,height))g.fill(0,0,width,height,0xd609090a);
            g.fillGradient(0,0,left,height,0x23000000|(accent(target)&0xffffff),0x00141414);
        }
        // Survey grid: faint hairlines with a registration cross on every node.
        for(int x=16;x<left-7;x+=35)g.fill(x,top,x+1,bottom,0x0affffff);
        for(int y=top;y<bottom;y+=35)g.fill(16,y,left-7,y+1,0x0affffff);
        for(int x=16;x<left-7;x+=35)for(int y=top;y<bottom;y+=35){
            g.fill(x-2,y,x+3,y+1,0x24ffffff);g.fill(x,y-2,x+1,y+3,0x24ffffff);
        }
        double sec=t*.001;
        for(int i=1;i<=89;i++){
            int x=16+(int)((i*1013.43+sec*(1+i%5)*.55)%max(1,left-25));
            int y=top+(int)(i*i*17.31%max(1,bottom-top));
            g.fill(x,y,x+1,y+1,((int)(72+44*sin(sec*.83+i))<<24)|0xd5e3f9);
        }
        // Side plate wipes in from the right edge; its seam is the only full-height rule.
        int plate=(int)ceil((right-left+11)*expo(t/400));
        g.fill(right+5-plate,top-2,right+5,bottom+4,0xeb141414);
        g.fill(right+5-plate,top-2,right+6-plate,bottom+4,LINE);
        g.fill(0,0,width,35,0xff141414);
        g.fill(0,bottom+8,width,height,0xed141414);
        g.fill(16,bottom+8,right,bottom+9,0xff282828);
        // The page tag flickers twice on entry, then holds.
        if(t>=100 || ((int)(t/25)&1)==1){g.fill(16,14,47,30,GOLD);text(g,dossier?"02":"01",24,18,INK,0,TECH);}
        text(g,NavText.tr(dossier?"atlas.header_file":"atlas.header"),56,18,WHITE,0,LABEL);
        int[] marks={0xfffe1aab,0xff3bffb7,0xfffefb3c};
        for(int i=0;i<3;i++)g.fill(right-68+i*4,18,right-66+i*4,26,marks[i]);
        boolean shut=mx>=right-52 && mx<right && my>=top-28 && my<top;
        if(shut)g.fill(right-52,14,right,30,WHITE);else outline(g,right-52,14,right,30,LINE);
        text(g,NavText.tr(dossier?"atlas.back":"atlas.close"),right-42,18,shut?INK:SOFT);
        int rule=16+(int)((right-16)*out(t/400));
        g.fill(16,35,rule,36,LINE);
        g.fill(16,35,min(rule,47),36,GOLD);
        if(nodes.isEmpty()){text(g,NavText.tr("atlas.empty"),20,top,WHITE,width-40);AtlasType.paint(g);return;}
        Node n=nodes.get(index);
        if(dossier)details(g,n);else radar(g,n,mx,my);
        boolean enabled=!dossier||(trade?market!=null:n.land());
        boolean hot=mx>=left && mx<right && my>=bottom-22 && my<bottom;
        if(hot && !wasHot)hotAt=System.nanoTime();
        wasHot=hot;
        double reveal=expo((t-120)/400);
        launch(g,enabled,hot,reveal);
        // The action reads in bold body type; English structure labels elsewhere stay small.
        if(reveal>.55)AtlasType.add(trade?(market==null?"市场未连接":"查看挂单    /    ENTER"):NavText.tr(!dossier?"atlas.open_file":enabled?"atlas.set_beacon":"atlas.no_entry"),left+9,bottom-17,
            enabled?INK:GRAY,right-left-58,AtlasType.BODY,10);
        String key=MAP.getTranslatedKeyMessage().getString();
        text(g,trade?"↑ ↓   选择资源      /      TAB   星球资料      /      ← →   切换天体":dossier&&!goods(n).isEmpty()?"TAB   资源行情      /      ← →   切换天体      /      ESC   星图":NavText.tr(dossier?"atlas.footer_file":"atlas.footer_map",key),16,height-17,GRAY,width-100);
        text(g,String.format(Locale.ROOT,"BODIES  %02d",nodes.size()),right-58,height-17,SOFT,58,TECH);
        AtlasType.paint(g);if(change!=0 && elapsed(change)<SWEEP)matrix(g);
    }
    private long hotAt;
    private boolean wasHot;
    /** Primary action: signal block with a cut corner, hatching and an arrow. Hover brightens the block, nudges the
     * arrow and sends one slanted paper sheen across, as the Afterglow launch block does. */
    private void launch(GuiGraphics g,boolean enabled,boolean hot,double reveal){
        int x0=left,y0=bottom-22,x1=right,y1=bottom,cut=6;
        int fill=enabled?(hot?0xfffff35c:GOLD):RAISED;
        int edge=x0+(int)ceil((x1-x0)*reveal);
        for(int y=y0;y<y1;y++){
            int end=min(edge,x1-max(0,y-(y1-cut)));
            if(end>x0)g.fill(x0,y,end,y+1,fill);
        }
        if(!enabled){outline(g,x0,y0,x1,y1,LINE);return;}
        if(reveal<1)return;
        int hatch=x1-44;
        for(int y=y0+3;y<y1-3;y++){
            int end=x1-24;
            for(int s=hatch-Math.floorMod(y,6);s<end;s+=6)if(s+2>hatch)g.fill(max(s,hatch),y,min(s+2,end),y+1,0xffd6c600);
        }
        double sheen=elapsed(hotAt)/320;
        if(hot && sheen<1){
            int front=x0+(int)((x1-x0+30)*sheen*sheen*(3-2*sheen));
            for(int y=y0;y<y1;y++){
                int b=front-(y-y0)/2,end=x1-max(0,y-(y1-cut));
                if(b>x0 && b-14<end)g.fill(max(x0,b-14),y,min(b,end),y+1,0x73ffffff);
            }
        }
        int cy=(y0+y1)/2,ax=x1-10+(hot?3:0);
        g.fill(ax-9,cy,ax,cy+1,INK);
        for(int i=1;i<=3;i++){g.fill(ax-1-i,cy-i,ax-i,cy-i+1,INK);g.fill(ax-1-i,cy+i,ax-i,cy+i+1,INK);}
    }
    private void radar(GuiGraphics g,Node n,int mx,int my){
        double lift=1-pow(1-unit(elapsed(opened)/OPEN),3);
        int cx=(left+8)/2,cy=(top+bottom)/2+6;
        // The bezel reaches r/ORBIT, so this keeps it inside the chart and clear of the side plate.
        int r=min((int)((cx-16)*ORBIT),(int)((bottom-top-42)*0.85));
        double tilt=0.96-0.49*lift;
        r=(int)(r*(0.48+lift*0.52));
        text(g,NavText.tr(spread?"atlas.orbit_spread":"atlas.orbit"),18,top+2,SOFT,0,LABEL);
        g.fill(18,cy,left-10,cy+1,0xff282828);
        g.fill(cx,top+16,cx+1,bottom-12,0xff282828);
        int sx=cx,sy=cy;
        // Background plane: the selected body's frame id as hollow display type. It drifts in on every pick.
        AtlasType.ghost(n.body.frame().getName().toUpperCase(Locale.ROOT),14-(int)round(24*(1-expo(elapsed(picked)/600))),bottom-70,0xff282828,44,left-30);
        // Legend: the same pips mark enterable bodies at the stalk feet and in the list.
        String entry=NavText.tr("atlas.legend_entry"),watch=NavText.tr("atlas.legend_observe");
        int wide=font.width(entry),key=left-32-wide-font.width(watch),key2=key+wide+14;
        g.fill(key,top+5,key+3,top+8,MINT);text(g,entry,key+6,top+2,SOFT);
        g.fill(key2,top+5,key2+3,top+8,GRAY);text(g,watch,key2+6,top+2,GRAY);
        drawRings(g,cx,cy,r,tilt,spread?-1.2+index*2.4:n.phase);
        if(bodyX.length!=nodes.size()){bodyX=new int[nodes.size()];bodyY=new int[nodes.size()];}
        for(int i=0;i<nodes.size();i++){
            Node a=nodes.get(i);
            double radius=a.distance==0?0:r*(0.21+0.79*i/max(1.,nodes.size()-1));
            // Fan out nearly coincident bearings in schematic mode.
            double theta=(spread ? -1.2+i*2.4 : a.phase)+(1-lift)*0.7;
            int x=cx+(int)(radius*cos(theta)),base=cy+(int)(radius*tilt*sin(theta));
            int y=max(top+27,base-(int)(lift*(i==index?20:7)));
            g.fill(x,y,x+1,base+1,i==index?GOLD:GRAY);
            dot(g,x,base,1,a.land()?MINT:GRAY);
            if(abs(mx-x)<9 && abs(my-y)<9)hover=i;
            int size=a.body.extras().star()?6:i==index?4:3;
            if(a.body.extras().star()){
                // The star burns: three translucent halos around a hot core.
                dot(g,x,y,size+5,0x14000000|(a.color&0xffffff));
                dot(g,x,y,size+3,0x26000000|(a.color&0xffffff));
                dot(g,x,y,size+1,0x50000000|(a.color&0xffffff));
                dot(g,x,y,size,a.color);
                dot(g,x,y,size-3,0xfffff4dc);
            }else{
                // Planets are lit from the star at the chart centre.
                dot(g,x,y,size+2,0x30000000|(a.color&0xffffff));
                body(g,x,y,size,a.color,cx-x,cy-y);
            }
            if(i==index){sx=x;sy=y;}
            bodyX[i]=x;bodyY[i]=base;
        }
        // Orbit numbers ride the horizontal axis at each ring's right end. They flick on once the chart has
        // settled and give way to any body sitting on that spot and to the selection's name tag.
        int tag=max(18,min(sx+12,left-85));
        int span=nodes.size()>1?(int)(r*.79/(nodes.size()-1)):0;
        double settle=elapsed(opened)-OPEN;
        if(span>=14 && settle>=0 && (settle>=100 || ((int)(settle/25)&1)==1))
            outer:for(int i=0;i<nodes.size();i++){
                if(nodes.get(i).distance==0)continue;
                int x=cx+(int)(r*(0.21+0.79*i/max(1.,nodes.size()-1)));
                for(int b=0;b<nodes.size();b++)if(abs(bodyX[b]-x-7)<10 && abs(bodyY[b]-cy-7)<10)continue outer;
                if(x+14>tag && x<tag+74 && cy+12>sy-19 && cy+3<sy+7)continue;
                text(g,String.format(Locale.ROOT,"%02d",i+1),x+2,cy+3,i==index?SOFT:0xff626262,0,TECH);
            }
        // Selection locks on: the brackets close in and the name tag wipes out of the target.
        double since=elapsed(picked),pick=out(since/200);
        int d=9+(int)round(8*(1-pick));
        int reach=tag+(int)ceil(72*pick);
        g.fill(tag,sy-19,reach,sy-5,GOLD);
        // Readout under the tag: the body's radius, the one figure every body has.
        g.fill(tag,sy-5,reach,sy+7,0xe6141414);
        if(pick>.55){
            text(g,name(n),tag+5,sy-16,INK,62);
            text(g,"R  "+NavText.km(n.body.radius()),tag+5,sy-3,SOFT,62,TECH);
        }
        // Once closed, the brackets confirm the lock with one quick flick, then reticle ticks draw in toward the body.
        if(since<200 || since>=300 || ((int)((since-200)/25)&1)==1)for(int k=-1;k<=1;k+=2)for(int j=-1;j<=1;j+=2){
            g.fill(sx+k*d,sy+j*d,sx+k*d+1,sy+j*(d-4),GOLD);
            g.fill(sx+k*d,sy+j*d,sx+k*(d-4),sy+j*d+1,GOLD);
        }
        int tick=(int)ceil((d-6)*out((since-200)/120));
        if(tick>0){
            g.fill(sx-d,sy,sx-d+tick,sy+1,0xccfcea00);
            g.fill(sx+d+1-tick,sy,sx+d+1,sy+1,0xccfcea00);
            g.fill(sx,sy-d,sx+1,sy-d+tick,0xccfcea00);
        }
        // One ping per selection: a square pulse leaves the brackets and fades within 300 ms.
        double ping=elapsed(picked)/300;
        if(ping<1){
            int s=10+(int)round(16*out(ping));
            outline(g,sx-s,sy-s,sx+s+1,sy+s+1,((int)(0xb0*(1-ping))<<24)|(GOLD&0xffffff));
        }
        text(g,NavText.tr(spread?"atlas.space_restore":"atlas.space_spread"),18,bottom-11,GRAY,0,LABEL);
        text(g,NavText.tr("atlas.index",index+1,nodes.size()),left,top+2,SOFT,0,TECH);
        count=max(1,(bottom-top-43)/20);
        first=max(0,min(max(first,index-count+1),min(index,nodes.size()-count)));
        double t=elapsed(opened);
        for(int i=first;i<min(nodes.size(),first+count);i++){
            Node a=nodes.get(i);
            int y=top+16+(i-first)*20;
            // Rows wipe in from the plate edge, 40 ms apart; text follows once the row is half drawn.
            double in=expo((t-80-40*(i-first))/400);
            if(in<=0)continue;
            if(mx>=left && mx<right && my>=y && my<y+19)hover=i;
            boolean sel=i==index,on=sel && pick>.5;
            int x0=right-(int)ceil((right-left)*in);
            g.fill(x0,y,right,y+18,i==hover && !sel?LINE:0xff1f1f1f);
            if(sel){
                int front=max(x0,left+(int)ceil((right-left)*pick));
                g.fill(max(x0,left),y,front,y+18,WHITE);
                // The inversion is led by a signal edge until it reaches the far side.
                if(pick<1 && front>left+3)g.fill(front-3,y,front,y+18,GOLD);
                if(in>=1)g.fill(left,y,left+2,y+18,GOLD);
            }
            if(in<.55)continue;
            text(g,String.format(Locale.ROOT,"%02d",i+1),left+6,y+5,on?INK:GRAY,0,TECH);
            if(!image(g,a,"icon",left+21,y+3,12,12))dot(g,left+27,y+9,2,accent(a));
            text(g,name(a),left+36,y+5,on?INK:WHITE,right-left-81);
            if(a.land() && !on)g.fill(right-37,y+8,right-34,y+11,MINT);
            text(g,NavText.tr(a.land()?"atlas.row_entry":"kind.observe"),right-31,y+5,on?INK:a.land()?SOFT:GRAY);
        }
        // Scroll track beside a list that does not fit.
        if(nodes.size()>count){
            int y0=top+16,h=count*20-2;
            g.fill(right+3,y0,right+5,y0+h,LINE);
            int t0=y0+h*first/nodes.size(),t1=y0+h*(first+count)/nodes.size();
            g.fill(right+3,t0,right+5,max(t1,t0+4),SOFT);
        }
    }
    /** Both pages share one texture sized from the chart width, so flipping pages never reallocates it. */
    private int canvasSize(){return min(1536,max(256,(int)(2*((left+8)/2-16)*minecraft.getWindow().getGuiScale())));}
    /** True when the cached texture must be repainted. The ARGB buffer is reused across repaints, so
     * scrolling through bodies redraws in place instead of allocating megabytes per step. */
    private boolean prepare(int size,int page,boolean spreadOut){
        boolean fresh=rings==null || ringRadius!=size;
        if(fresh){
            releaseRings();
            rings=new net.minecraft.client.renderer.texture.DynamicTexture(size,size,true);
            ringId=minecraft.getTextureManager().register("afterglow_orbits",rings);
            ringRadius=size;
        }
        if(!fresh && ringSelection==index && ringPage==page && ringSpread==spreadOut)return false;
        ringSelection=index;ringPage=page;ringSpread=spreadOut;
        if(canvas==null || canvas.getWidth()!=size)
            canvas=new java.awt.image.BufferedImage(size,size,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        return true;
    }
    private java.awt.Graphics2D pen(){
        var pen=canvas.createGraphics();
        pen.setComposite(java.awt.AlphaComposite.Clear);
        pen.fillRect(0,0,canvas.getWidth(),canvas.getHeight());
        pen.setComposite(java.awt.AlphaComposite.SrcOver);
        pen.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
        pen.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL,java.awt.RenderingHints.VALUE_STROKE_PURE);
        pen.translate(canvas.getWidth()*.5,canvas.getHeight()*.5);
        return pen;
    }
    private void upload(){
        int size=canvas.getWidth();
        int[] pixels=((java.awt.image.DataBufferInt)canvas.getRaster().getDataBuffer()).getData();
        var nativeImage=rings.getPixels();
        for(int k=0;k<pixels.length;k++){
            int c=pixels[k];
            nativeImage.setPixelRGBA(k%size,k/size,(c&0xff00ff00)|((c>>>16)&255)|((c&255)<<16));
        }
        rings.upload();rings.setFilter(true,false);
    }
    /** Radial ticks from inner to outer share of the canvas radius, every step degrees. */
    private static void ticks(java.awt.Graphics2D pen,double s,int count,int major,int minor,double inMajor,double inMinor,double in,double outer){
        for(int k=0;k<count;k++){
            double a=2*PI*k/count,r0=s*(k%major==0?inMajor:k%minor==0?inMinor:in),r1=s*outer;
            pen.setColor(new java.awt.Color(k%major==0?0xd0b3b3b3:k%minor==0?0x9a8a8a8a:0x66626262,true));
            pen.draw(new java.awt.geom.Line2D.Double(r0*cos(a),r0*sin(a),r1*cos(a),r1*sin(a)));
        }
    }
    // Rasterize once at device resolution. The opening motion scales the cached texture.
    private void drawRings(GuiGraphics g,int cx,int cy,int r,double tilt,double mark){
        if(r<1)return;
        int size=canvasSize();
        if(prepare(size,0,spread)){
            var pen=pen();
            try{
                double s=size*.5;
                // Orbits fade toward the far side of the tilted plane: the texture's top becomes the back of the chart.
                // The selected orbit is the signal track over a soft glow.
                for(int i=0;i<nodes.size();i++){
                    if(nodes.get(i).distance==0)continue;
                    double radius=s*ORBIT*(.21+.79*i/max(1.,nodes.size()-1));
                    var orbit=new java.awt.geom.Ellipse2D.Double(-radius,-radius,2*radius,2*radius);
                    float back=(float)-radius,front=(float)radius;
                    if(i==index){
                        pen.setStroke(new java.awt.BasicStroke(5f));
                        pen.setPaint(new java.awt.GradientPaint(0,back,new java.awt.Color(0x00fcea00,true),0,front,new java.awt.Color(0x30fcea00,true)));
                        pen.draw(orbit);
                        pen.setStroke(new java.awt.BasicStroke(1.65f));
                        pen.setPaint(new java.awt.GradientPaint(0,back,new java.awt.Color(0x60fcea00,true),0,front,new java.awt.Color(0xf0fcea00,true)));
                    }else{
                        pen.setStroke(new java.awt.BasicStroke(1.1f));
                        pen.setPaint(new java.awt.GradientPaint(0,back,new java.awt.Color(0x38626262,true),0,front,new java.awt.Color(0xa08a8a8a,true)));
                    }
                    pen.draw(orbit);
                }
                // Measured bezel: 2° ticks, longer every 10° and 30°, and a signal arc at the selected bearing.
                pen.setStroke(new java.awt.BasicStroke(1.2f));
                ticks(pen,s,180,15,5,.915,.94,.955,.975);
                pen.setColor(new java.awt.Color(0x70484848,true));
                pen.draw(new java.awt.geom.Ellipse2D.Double(-s*.99,-s*.99,s*1.98,s*1.98));
                // Bearing mark: a solid signal arc with fading shoulders.
                pen.setStroke(new java.awt.BasicStroke(3f,java.awt.BasicStroke.CAP_BUTT,java.awt.BasicStroke.JOIN_MITER));
                double at=-toDegrees(mark);
                for(int k=0;k<3;k++){
                    pen.setColor(new java.awt.Color(k==1?GOLD:0x5afcea00,true));
                    pen.draw(new java.awt.geom.Arc2D.Double(-s*.99,-s*.99,s*1.98,s*1.98,at+(k==0?-16:k==1?-8:8),k==1?16:8,java.awt.geom.Arc2D.OPEN));
                }
            }finally{pen.dispose();}
            upload();
        }
        int w=(int)round(r/ORBIT),h=(int)round(w*tilt);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.blit(ringId,cx-w,cy-h,0,0,2*w,2*h,2*w,2*h);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }
    /** Dossier bezel around the portrait. Turns in from −45° with a fade over 300 ms. */
    private void dial(GuiGraphics g,int cx,int cy,int w,int color,double since){
        if(prepare(canvasSize(),1,false)){
            var pen=pen();
            try{
                double s=canvas.getWidth()*.5;
                pen.setStroke(new java.awt.BasicStroke(1.2f));
                ticks(pen,s,120,10,5,.89,.92,.94,.97);
                pen.setColor(new java.awt.Color(0x60626262,true));
                pen.draw(new java.awt.geom.Ellipse2D.Double(-s*.86,-s*.86,s*1.72,s*1.72));
                pen.setStroke(new java.awt.BasicStroke(3f,java.awt.BasicStroke.CAP_BUTT,java.awt.BasicStroke.JOIN_MITER));
                pen.setColor(new java.awt.Color(color,true));
                pen.draw(new java.awt.geom.Arc2D.Double(-s*.99,-s*.99,s*1.98,s*1.98,18,48,java.awt.geom.Arc2D.OPEN));
            }finally{pen.dispose();}
            upload();
        }
        double k=out(since/300);
        var pose=g.pose();
        pose.pushPose();
        pose.translate(cx,cy,0);
        pose.mulPose(com.mojang.math.Axis.ZP.rotationDegrees((float)(-45*(1-k))));
        pose.translate(-cx,-cy,0);
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        g.setColor(1,1,1,(float)k);
        g.blit(ringId,cx-w,cy-w,0,0,2*w,2*w,2*w,2*w);
        g.setColor(1,1,1,1);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
        pose.popPose();
    }
    private void releaseRings(){
        if(ringId!=null)minecraft.getTextureManager().release(ringId);
        rings=null;ringId=null;ringRadius=-1;
    }
    @Override public void removed(){releaseRings();canvas=null;super.removed();}
    private void details(GuiGraphics g,Node n){
        // The bezel's inner ticks start at 0.89 of its radius, so the portrait stays inside them.
        int cx=(left+10)/2,cy=(top+bottom)/2,bezel=max(24,min(cx-14,(bottom-top-16)/2)),r=max(14,(int)(bezel*.86)-6);
        double since=elapsed(max(change,picked));
        g.flush();
        boolean shown=Vault.portrait(n.body,cx,cy,r);
        if(!shown)text(g,NavText.tr("atlas.no_image"),cx-30,cy,GRAY);
        else if(Vault.sketch(n.body))text(g,"月面示意  /  地形待同步",18,top+14,GRAY,left-26);
        int color=accent(n),w=right-left;
        dial(g,cx,cy,bezel,color,since);
        text(g,NavText.tr("atlas.figure",index+1,n.body.frame().getName()),18,top,SOFT,left-26,TECH);
        g.fill(left,top+1,left+3,top+1+(int)ceil(21*out(since/200)),color);
        // Accent block passes over the name: its front leads, its tail uncovers the new text.
        double sweep=since/320;
        if(sweep<1){
            int x0=left+6,span=w-6;
            int front=x0+(int)(span*expo(sweep/.55)),tail=x0+(int)(span*expo((sweep-.45)/.55));
            if(front>tail)g.fill(tail,top+1,front,top+22,GOLD);
        }
        if(sweep>=.72)AtlasType.headline(name(n),left+10,top+1,WHITE,w-13);
        var meta=spec(n);
        var items=goods(n);
        if(items.isEmpty())trade=false;
        if(!items.isEmpty()){
            // Tabs invert to paper when selected; yellow stays reserved for the action below.
            int mid=(left+right)/2;
            g.fill(left,top+30,mid-1,top+47,trade?RAISED:WHITE);
            g.fill(mid,top+30,right,top+47,trade?WHITE:RAISED);
            text(g,"星球资料",left+6,top+34,trade?SOFT:INK,w/2-7);
            text(g,"资源行情",mid+6,top+34,trade?INK:SOFT,w/2-7);
        }else text(g,"//   OBSERVATION",left,top+33,GRAY,w,LABEL);
        if(trade){rates(g,n,items);return;}
        int available=bottom-top-77;
        int step=max(13,min(32,available/6));
        String[] labels={"类型","半径","再入高度","环境","资源","探索"};
        var goods=new StringJoiner("  ·  ");for(var row:items)goods.add(value(row.getAsJsonObject(),"name",""));
        boolean visit=chart.has("visited")&&chart.getAsJsonArray("visited").contains(new JsonPrimitive(key(n)));
        String[] values={NavText.tr(n.body.extras().star()?"kind.star":n.land()?"atlas.kind_enterable":"atlas.kind_observed"),
            NavText.km(n.body.radius()),n.land()?NavText.blocks(n.body.linkedDimension().transitionHeight()):"—",
            value(meta,"environment","未登记")+(value(meta,"region","").isBlank()?"":" · "+value(meta,"region","")),items.isEmpty()?"未登记":goods.toString(),
            !n.land()?"仅观测":meta==null?"未登记":visit?"已到访":"未到访"};
        for(int j=0;j<labels.length;j++){
            int y=top+52+j*step;
            if(y+12>bottom-24)break;
            // Each rule draws left to right, 40 ms after the one above; its values follow.
            double k=out((since-60-40*j)/300);
            if(k<=0)break;
            g.fill(left,y,left+(int)ceil(w*k),y+1,LINE);
            g.fill(left,y,left+(int)ceil(6*k),y+1,SOFT);
            if(k<.5)continue;
            text(g,labels[j],left+2,y+max(2,(step-9)/2),GRAY,43);
            text(g,values[j],left+46,y+max(2,(step-9)/2),j==5&&visit?MINT:WHITE,w-47,TECH);
        }
        text(g,key(n),18,bottom-12,GRAY,left-28,TECH);
        if(chart.has("map")&&chart.has("visited")){
            int all=0,done=0;
            for(var body:nodes)if(body.land()&&spec(body)!=null){
                all++;if(chart.getAsJsonArray("visited").contains(new JsonPrimitive(key(body))))done++;
            }
            if(all>0&&left>220){
                int x=left-114;
                text(g,"到访   "+done+" / "+all,x,bottom-12,WHITE,60,TECH);
                g.fill(x+57,bottom-9,left-12,bottom-6,LINE);
                g.fill(x+57,bottom-9,x+57+(int)((left-69-x)*out(since/400))*done/all,bottom-6,GOLD);
            }
        }
    }
    private void rates(GuiGraphics g,Node n,JsonArray items){
        int w=right-left;
        resourceRow=min(resourceRow,items.size()-1);
        resourceTop=top+54;
        resourceGap=max(12,min(22,(bottom-top-123)/items.size()));
        int y=resourceTop;
        for(int i=0;i<items.size();i++){
            var row=items.get(i).getAsJsonObject();
            String key=value(row,"item","");
            boolean on=i==resourceRow;
            g.fill(left,y,right,y+resourceGap-1,on?WHITE:RAISED);
            if(on)g.fill(left,y,left+2,y+resourceGap-1,GOLD);
            text(g,value(row,"name",key),left+5,y+(resourceGap-9)/2,on?INK:WHITE,w-75);
            text(g,"参考 "+value(chart.getAsJsonObject("prices"),key,"—"),right-67,y+(resourceGap-9)/2,on?INK:GRAY,66,TECH);
            y+=resourceGap;
        }
        if(market==null){text(g,"行情未连接",left,y+6,GRAY,w);return;}
        String id=value(items.get(resourceRow).getAsJsonObject(),"item","");
        var supply=new TreeMap<String,Integer>();
        var prices=new TreeMap<String,Double>();
        int count=0,blocked=0;double low=Double.MAX_VALUE;String source="";
        for(var el:market.getAsJsonArray("quotes")){
            var q=el.getAsJsonObject();if(!id.equals(value(q,"item","")))continue;
            if(!value(q,"blocked","").isBlank()){blocked++;continue;}
            count+=q.get("count").getAsInt();
            double price=q.get("price").getAsDouble()/q.get("count").getAsDouble();
            String node=value(q,"node","—");
            supply.merge(node,q.get("count").getAsInt(),Integer::sum);
            prices.merge(node,price,Math::min);
            if(price<low){low=price;source=value(q,"node","");}
        }
        int j=max(11,min(18,(bottom-24-y)/3));
        text(g,count==0?"暂无可领取挂单":String.format(Locale.ROOT,"最低 %.2f / 件   ·   %s",low,source),left,y+2,count==0?GRAY:GOLD,w);
        text(g,"在售 "+count+"    /    本季成交 "+value(market.getAsJsonObject("sold"),id,"0"),left,y+2+j,WHITE,w);
        text(g,blocked>0?"本服不兼容   "+blocked+" 单":"计价单位   /   跨服协议积分",left,y+2+2*j,blocked>0?0xfffc6c00:GRAY,w);
        int line=y+3*j+8;
        for(var seller:prices.entrySet()){
            if(line+12>bottom-24)break;
            String node=seller.getKey();
            g.fill(left,line-3,right,line-2,LINE);
            text(g,node,left+3,line,GRAY,w-94);
            text(g,String.format(Locale.ROOT,"%d 件   %.2f / 件",supply.get(node),seller.getValue()),right-90,line,WHITE,90);
            line+=17;
        }
    }
    /** Page flip: ink tiles retract diagonally toward their corner, each trailing a short signal edge. */
    private void matrix(GuiGraphics g){
        double t=elapsed(change);
        for(int x=0;x<8;x++)for(int y=0;y<5;y++){
            double k=1-unit((t-x*17-y*13)/128);
            if(k<=0)continue;
            int x0=16+(right-16)*x/8,y0=top+(bottom-top)*y/5;
            int x1=16+(right-16)*(x+1)/8,y1=top+(bottom-top)*(y+1)/5;
            int ex=x0+(int)ceil((x1-x0)*k),ey=y0+(int)ceil((y1-y0)*k);
            g.fill(x0,y0,ex,ey,(x+y)%2==0?INK:0xff1f1f1f);
            if(k>.15 && k<.6)g.fill(ex-1,y0,ex,ey,0x80fcea00);
        }
    }
}
