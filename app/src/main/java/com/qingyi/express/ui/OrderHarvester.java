package com.qingyi.express.ui;

import com.qingyi.express.core.Carriers;
import com.qingyi.express.core.Json;
import com.qingyi.express.core.Model;
import com.qingyi.express.core.Model.PackageItem;
import com.qingyi.express.core.Model.Status;
import com.qingyi.express.core.StatusMapper;
import com.qingyi.express.core.TextParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 京东 / 拼多多订单页收割：在内置 WebView 里登录后执行 JS 抓取订单卡片文本，
 * 再用 TextParser 从卡片里提取运单号 / 取件码 / 驿站 / 快递公司，转成 PackageItem。
 * JS 选择器参考公开实现（Mac-XK/parcel-assistant 的 WebHarvest.swift）。
 */
public final class OrderHarvester {
    private OrderHarvester() {
    }

    public static final String UA_MOBILE = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_5 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Mobile/15E148 Safari/604.1";

    // ---------- 京东 ----------
    public static final String JD_HOME = "https://my.m.jd.com/index.html?sceneval=2";
    public static final String JD_LOGIN = "https://plogin.m.jd.com/login/login?appid=0&returnurl=https%3A%2F%2Fhome.m.jd.com%2FmyJd%2Fnewhome.action";

    public static final String JD_CLICK_ALL = "(function(){var els=[].slice.call(document.querySelectorAll('a,div,span,button'));for(var i=0;i<els.length;i++){var s=(els[i].textContent||'').trim();if(s==='全部订单'||s==='查看全部订单'){els[i].click();return 'clicked';}}var m=document.querySelector('.my_order_entrance');if(m){m.click();return 'entrance';}return 'none';})()";
    public static final String SCROLL_BOTTOM = "window.scrollTo(0, document.body.scrollHeight); 'ok'";

    public static final String JD_DISCOVER = "(function(){function txt(el){return el?(el.textContent||'').replace(/\\s+/g,' ').trim():'';}"
            + "function cardOf(el){var n=el;while(n&&n.parentElement){n=n.parentElement;if(n.querySelector&&n.querySelector('[class*=\"order_item\"]'))return n;}return null;}"
            + "var out=[],seen={};[].slice.call(document.querySelectorAll('[class*=\"order_state\"]')).forEach(function(st){var card=cardOf(st)||st.parentElement;if(!card)return;"
            + "var ep=card.querySelector('[data-eparam]');var json={};if(ep){var raw=ep.getAttribute('data-eparam')||'';try{json=JSON.parse(raw)}catch(e){try{json=JSON.parse(raw.replace(/&quot;/g,'\"'))}catch(e2){}}}"
            + "var id=String(json.orderid||'');if(!/^\\d{8,}$/.test(id)||seen[id])return;seen[id]=1;var cardTxt=txt(card);"
            + "out.push({orderId:id,statusHint:txt(st),shopName:txt(card.querySelector('[class*=\"shop_title\"]')),itemTitle:txt(card.querySelector('[class*=\"desc\"]')),delivery:txt(card.querySelector('[class*=\"order_wuliubar\"]')),timeText:''});});"
            + "return JSON.stringify({items:out,url:location.href,title:document.title,body:(document.body.innerText||'').slice(0,1500)});})()";

    // ---------- 拼多多 ----------
    public static final String PDD_ORDERS = "https://mobile.yangkeduo.com/orders.html";
    public static final String PDD_LOGIN = "https://mobile.yangkeduo.com/login.html";

    public static final String PDD_DISCOVER = "(function(){var out=[],seen={};var as=[].slice.call(document.querySelectorAll('a[href*=\"order_sn\"],a[href*=\"order_detail\"]'));"
            + "as.forEach(function(a){var m=(a.getAttribute('href')||'').match(/order_sn=([0-9]{6,}-?[0-9]{6,})/);if(!m)return;var id=m[1];if(seen[id])return;seen[id]=1;"
            + "var card=a;for(var i=0;i<6&&card.parentElement;i++){card=card.parentElement;if((card.innerText||'').length>60)break;}"
            + "out.push({orderSn:id,text:(card.innerText||'').replace(/\\s+/g,' ').slice(0,400)});});"
            + "if(out.length===0){var body=(document.body.innerText||'');var re=/order_sn=([0-9]{6,}-?[0-9]{6,})/g,mm,html=document.documentElement.innerHTML;while((mm=re.exec(html))){if(!seen[mm[1]]){seen[mm[1]]=1;out.push({orderSn:mm[1],text:body.slice(0,200)});}}}"
            + "return JSON.stringify({url:location.href,title:document.title,items:out,body:(document.body.innerText||'').slice(0,2000)});})()";

    /** 解析京东/拼多多订单页 JS 返回的 JSON，提取带运单号或取件码的订单 */
    public static List<PackageItem> parse(String channelId, String channelLabel, String raw) {
        List<PackageItem> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        Map<String, Object> env = Json.parseObject(raw);
        for (Object o : Json.list(env, "items")) {
            Map<String, Object> it = Json.obj(o);
            String orderId = Json.str(it, "orderId");
            if (orderId.isEmpty()) orderId = Json.str(it, "orderSn");
            String title = Json.str(it, "itemTitle");
            String shop = Json.str(it, "shopName");
            String delivery = Json.str(it, "delivery");
            String statusHint = Json.str(it, "statusHint");
            String text = Json.str(it, "text");
            String combined = (title + " " + shop + " " + delivery + " " + statusHint + " " + text).trim();
            TextParser.Parsed parsed = TextParser.parse(combined);
            boolean hasNumber = !parsed.trackingNumber.isEmpty();
            boolean hasCode = !parsed.pickupCode.isEmpty();
            if (!hasNumber && !hasCode) continue;
            PackageItem p = new PackageItem();
            p.trackingNumber = hasNumber ? parsed.trackingNumber : ("CODE-" + parsed.pickupCode).toUpperCase();
            p.carrierCode = parsed.carrierCode;
            p.carrierName = parsed.carrierName.isEmpty() ? (parsed.carrierCode.isEmpty() ? "未知承运商" : Carriers.nameOf(parsed.carrierCode)) : parsed.carrierName;
            p.pickupCode = parsed.pickupCode;
            p.pickupCodeState = hasCode ? "ok" : "";
            p.stationName = parsed.station;
            p.courierName = parsed.courierName;
            p.courierPhone = parsed.courierPhone;
            p.title = title.isEmpty() ? (shop.isEmpty() ? channelLabel + "订单" : shop) : title;
            if (p.title.length() > 40) p.title = p.title.substring(0, 40) + "…";
            Status st;
            if (parsed.isPickup) st = Status.PICKUP;
            else if (parsed.status != null) st = parsed.status;
            else if (combined.matches(".*(已完成|已签收|交易完成|已收货|已取件).*")) st = Status.DELIVERED;
            else st = Status.IN_TRANSIT;
            p.status = st;
            String ctx = parsed.context.isEmpty() ? (delivery.isEmpty() ? statusHint : delivery) : parsed.context;
            if (!ctx.isEmpty()) {
                List<Model.TrackEvent> events = new ArrayList<>();
                events.add(new Model.TrackEvent(com.qingyi.express.core.Store.nowIso(), ctx, null));
                p.events = StatusMapper.normalizeEvents(events);
            }
            p.fetchedAt = com.qingyi.express.core.Store.nowIso();
            p.updatedAt = p.fetchedAt;
            out.add(p);
        }
        return out;
    }
}
