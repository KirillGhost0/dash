package com.constructforspace.client;

import com.constructforspace.ConstructForSpace;
import com.constructforspace.Packets;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;

public final class CatalogScreen extends Screen {
    private static final int PANEL_W=310, PANEL_H=224, COLS=8, CELL=22, PAGE=48;
    private enum Tab { ALL, FAVORITES, HISTORY, INVENTORY }
    private record Entry(String id, ItemStack stack, String search, int slot) {}
    private final LocalCatalog saved = new LocalCatalog();
    private final List<Entry> all = new ArrayList<>();
    private final Map<String,Entry> byId = new HashMap<>();
    private List<Entry> filtered = List.of();
    private Tab tab = Tab.ALL;
    private int page, x, y;
    private Entry selected;
    private EditBox search, count;
    private Button issue, favorite, regen, prev, next;
    private final List<Button> tabs = new ArrayList<>();
    private boolean regeneration, waiting, ready;
    private Component status = tr("connecting");
    private long requestAt;

    public CatalogScreen() {
        super(Component.literal("Construct for Space"));
        for (var item : BuiltInRegistries.ITEM) {
            var stack = item.getDefaultInstance();
            if (stack.isEmpty()) continue;
            var id = BuiltInRegistries.ITEM.getKey(item).toString();
            var e = entry(id, stack, -1);
            all.add(e); byId.put(id,e);
        }
        all.sort(Comparator.comparing(Entry::id));
    }
    private static Component tr(String key, Object... args) { return Component.translatable("cfs."+key, args); }
    private static Entry entry(String id, ItemStack stack, int slot) {
        return new Entry(id, stack, (stack.getHoverName().getString()+" "+id).toLowerCase(Locale.ROOT), slot);
    }
    @Override protected void init() {
        x=(width-PANEL_W)/2; y=(height-PANEL_H)/2;
        String previousSearch = search == null ? "" : search.getValue();
        String previousCount = count == null ? "64" : count.getValue();
        tabs.clear();
        String[] names={"all","favorites","history","inventory"};
        for (int i=0;i<names.length;i++) {
            final Tab t=Tab.values()[i];
            tabs.add(button(tr(names[i]), x+6+i*75,y+20,73,18, () -> { tab=t; selected=null; page=0; filter(); }));
        }
        search=new EditBox(font,x+7,y+44,174,18,tr("search"));
        search.setMaxLength(100); search.setValue(previousSearch); search.setHint(tr("search_hint"));
        search.setResponder(s -> { page=0; filter(); }); addRenderableWidget(search);
        count=new EditBox(font,x+190,y+91,112,18,tr("count"));
        count.setMaxLength(4); count.setFilter(s -> s.matches("[0-9]{0,4}")); count.setValue(previousCount);
        count.setResponder(s -> refreshButtons()); addRenderableWidget(count);
        button(Component.literal("1"),x+190,y+112,36,17,()->count.setValue("1"));
        button(Component.literal("64"),x+228,y+112,36,17,()->count.setValue("64"));
        button(Component.literal("2304"),x+266,y+112,36,17,()->count.setValue("2304"));
        issue=button(tr("give"),x+190,y+132,112,20,this::issue);
        favorite=button(tr("star"),x+190,y+154,112,18,this::toggleFavorite);
        regen=button(tr("regen_off"),x+190,y+176,112,20,()->send(regeneration?Packets.REGEN_OFF:Packets.REGEN_ON,"",0,-1));
        prev=button(Component.literal("<"),x+7,y+200,22,18,()->changePage(-1));
        next=button(Component.literal(">"),x+159,y+200,22,18,()->changePage(1));
        filter();
        if (!ready && !waiting) send(Packets.STATUS,"",0,-1);
    }
    private Button button(Component text,int bx,int by,int w,int h,Runnable fn) {
        return addRenderableWidget(Button.builder(text,b->fn.run()).bounds(bx,by,w,h).build());
    }
    private List<Entry> inventoryEntries() {
        var result=new ArrayList<Entry>();
        if (minecraft==null || minecraft.player==null) return result;
        for (int i=0;i<36;i++) {
            var stack=minecraft.player.getInventory().getItem(i).copy();
            if (!stack.isEmpty()) result.add(entry(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),stack,i));
        }
        return result;
    }
    private void filter() {
        List<Entry> source=switch(tab) {
            case ALL -> all;
            case FAVORITES -> saved.favorites.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
            case HISTORY -> saved.history.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
            case INVENTORY -> inventoryEntries();
        };
        String q=(search==null?"":search.getValue()).strip().toLowerCase(Locale.ROOT);
        String[] tokens=q.isEmpty()?new String[0]:q.split("\\s+");
        filtered=source.stream().filter(e -> {
            for(String token:tokens) {
                if (token.startsWith("@")) {
                    if (!e.id.substring(0,e.id.indexOf(':')).contains(token.substring(1))) return false;
                } else if (!e.search.contains(token)) return false;
            }
            return true;
        }).toList();
        page=Math.min(page,pages()-1);
        if (selected!=null && tab==Tab.INVENTORY) {
            Entry previous=selected;
            selected=source.stream().filter(e -> e.slot==previous.slot && e.id.equals(previous.id)).findFirst().orElse(null);
        }
        refreshButtons();
    }
    private int pages() { return Math.max(1,(filtered.size()+PAGE-1)/PAGE); }
    private void changePage(int delta) { page=Math.max(0,Math.min(pages()-1,page+delta)); refreshButtons(); }
    private int quantity() {
        try { int n=Integer.parseInt(count.getValue()); return n>=1&&n<=ConstructForSpace.MAX_COUNT?n:0; }
        catch (RuntimeException e) { return 0; }
    }
    private void refreshButtons() {
        if(issue==null) return;
        issue.active=ready&&!waiting&&selected!=null&&quantity()>0;
        issue.setMessage(tr(tab==Tab.INVENTORY?"duplicate":"give"));
        favorite.active=selected!=null;
        favorite.setMessage(tr(selected!=null&&saved.favorites.contains(selected.id)?"unstar":"star"));
        regen.active=ready&&!waiting;
        regen.setMessage(tr(regeneration?"regen_on":"regen_off"));
        prev.active=page>0; next.active=page+1<pages();
        for(int i=0;i<tabs.size();i++) tabs.get(i).active=i!=tab.ordinal();
    }
    private void toggleFavorite() {
        if(selected==null) return;
        saved.toggle(selected.id); filter();
    }
    private void issue() {
        if(selected==null||quantity()==0) return;
        send(tab==Tab.INVENTORY?Packets.DUPLICATE:Packets.GIVE,selected.id,quantity(),selected.slot);
    }
    private void send(int action,String id,int n,int slot) {
        if(waiting) return;
        waiting=true; requestAt=System.currentTimeMillis(); status=tr("connecting"); refreshButtons();
        try { PacketDistributor.sendToServer(new Packets.Request(action,id,n,slot)); }
        catch (RuntimeException ex) { waiting=false; ready=false; status=tr("no_server"); refreshButtons(); }
    }
    public void acceptReply(Packets.Reply reply) {
        waiting=false; ready=!reply.status().equals("denied"); regeneration=reply.regeneration();
        status=tr(reply.status(),reply.inserted());
        if(reply.inserted()>0 && !reply.itemId().isEmpty()) saved.remember(reply.itemId());
        filter();
    }
    @Override public void tick() {
        if(minecraft==null||minecraft.player==null||!ConstructForSpace.hasStick(minecraft.player)) { onClose(); return; }
        if(waiting && System.currentTimeMillis()-requestAt>5000) { waiting=false; ready=false; status=tr("no_server"); refreshButtons(); }
        // Refresh inventory while open, without scanning world entities or chunks.
        if(tab==Tab.INVENTORY && minecraft.player.tickCount%10==0) filter();
    }
    private Entry at(double mx,double my) {
        int gx=(int)Math.floor(mx-(x+7)), gy=(int)Math.floor(my-(y+65));
        if(gx<0||gx>=COLS*CELL||gy<0||gy>=6*CELL) return null;
        int idx=page*PAGE+gy/CELL*COLS+gx/CELL;
        return idx<filtered.size()?filtered.get(idx):null;
    }
    @Override public boolean mouseClicked(double mx,double my,int button) {
        Entry e=at(mx,my);
        if(e!=null && (button==0||button==1)) {
            selected=e;
            if(button==1) toggleFavorite(); else refreshButtons();
            return true;
        }
        return super.mouseClicked(mx,my,button);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy) {
        if(mx>=x+7&&mx<x+183&&my>=y+65&&my<y+197&&dy!=0) { changePage(dy>0?-1:1); return true; }
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0x99000000);
        g.fill(x,y,x+PANEL_W,y+PANEL_H,0xff292d32);
        g.renderOutline(x,y,PANEL_W,PANEL_H,0xff87939c);
        g.drawString(font,title,x+7,y+6,0xfff1f3f5,false);
        g.drawString(font,tr("count"),x+190,y+80,0xffc7d2dc,false);
        Entry hover=at(mx,my);
        for(int i=0;i<PAGE;i++) {
            int px=x+7+(i%COLS)*CELL,py=y+65+(i/COLS)*CELL;
            int idx=page*PAGE+i;
            Entry e=idx<filtered.size()?filtered.get(idx):null;
            boolean sel=e!=null&&selected!=null&&e.id.equals(selected.id)&&e.slot==selected.slot;
            g.fill(px,py,px+21,py+21,sel?0xff2b6b80:e!=null&&e==hover?0xff58616a:0xff41474e);
            if(e!=null) {
                g.renderItem(e.stack,px+2,py+2);
                if(tab==Tab.INVENTORY) g.renderItemDecorations(font,e.stack,px+2,py+2);
                if(saved.favorites.contains(e.id)) g.fill(px+17,py+2,px+20,py+5,0xffffcf55);
            }
        }
        if(selected!=null) {
            g.renderItem(selected.stack,x+190,y+61);
            g.drawString(font,font.plainSubstrByWidth(selected.stack.getHoverName().getString(),91),x+211,y+65,0xfff1f3f5,false);
        } else g.drawString(font,tr("select"),x+190,y+65,0xffc7d2dc,false);
        g.drawCenteredString(font,(page+1)+" / "+pages()+"  ("+filtered.size()+")",x+94,y+205,0xfff1f3f5);
        g.drawString(font,font.plainSubstrByWidth(status.getString(),112),x+190,y+204,0xffb9e2be,false);
        super.render(g,mx,my,partial);
        if(hover!=null) g.renderTooltip(font,hover.stack,mx,my);
        else if(mx>=x+190&&mx<=x+302&&my>=y+200&&my<y+224) g.renderTooltip(font,status,mx,my);
    }
}
