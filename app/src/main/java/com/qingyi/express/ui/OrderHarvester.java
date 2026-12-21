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
    /** 拼多多扫码登录用电脑浏览器 UA（登录页有「扫码登录」标签，用手机 App 扫码不会挤掉手机登录） */
    public static final String PC_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    // ---------- 京东 ----------
    public static final String JD_HOME = "https://my.m.jd.com/index.html?sceneval=2";
    public static final String JD_LOGIN = "https://plogin.m.jd.com/login/login?appid=0&returnurl=https%3A%2F%2Fhome.m.jd.com%2FmyJd%2Fnewhome.action";

    // ---------- 京东电脑版（passport.jd.com 扫码/密码/短信登录；order.jd.com 订单列表） ----------
    public static final String JD_PC_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    public static final String JD_PC_LOGIN = "https://passport.jd.com/new/login.aspx";
    public static final String JD_PC_ORDERS = "https://order.jd.com/center/list.action";
    public static final String JD_PC_HOME = "https://www.jd.com/";

    /** 京东电脑版订单卡片提取（结构参考公开实现 guotrace jd_render.py，按订单卡片 DOM 读取） */
    public static final String JD_PC_DISCOVER = "(function(){"
            + "if(document.readyState==='loading') return JSON.stringify({state:'loading',items:[]});"
            + "var login=['passport.jd.com','plogin.m.jd.com'].includes(location.hostname);"
            + "var text=document.body?document.body.innerText:'';"
            + "if(login||/请(先|重新)?登录后查看订单|登录(状态)?已失效/.test(text)) return JSON.stringify({state:'login',items:[]});"
            + "if(/请完成安全验证|请先完成验证|请拖动滑块|访问受限|账号存在风险|安全校验/.test(text)) return JSON.stringify({state:'check',items:[]});"
            + "var selector='[class*=\"orderCard-\"],.order-item,.order_item,.orderItem,.order-card,.order_box,.order-tb tbody[id^=\"tb-\"]';"
            + "var cards=[].slice.call(document.querySelectorAll(selector)).filter(function(c){return !c.querySelector(selector)&&c.getClientRects().length;});"
            + "var rows=cards.slice(0,60).map(function(card){"
            + "var get=function(name,more){var el=card.querySelector('[class*=\"'+name+'-\"],'+more);return (el&&el.innerText||'').trim();};"
            + "var title=get('productTitle','.goods-name,.goods_name,.p-name,.sku-name,.product-name,.item-name').slice(0,160);"
            + "var imgEl=card.querySelector('[class*=\"goodImg-\"] img,.goods-img img,.p-img img,.goods_img img,.sku-img img,.p-img a img');"
            + "var pic=(imgEl&&(imgEl.getAttribute('data-lazy-img')||imgEl.src))||'';"
            + "var status=get('statusText','.order-status,.order_status,.orderStatus,.status,.state .ftx-02,.state .ftx-03').slice(0,32);"
            + "var logistics=[].slice.call(card.querySelectorAll('[class*=\"logisticsBar-\"],.logistics,.logistics-info,.track-info,.express-info,.order-track,.logistics_info')).map(function(el){return el.innerText||'';}).join(' ');"
            + "var ticket=logistics.match(/(?:取件码|取货码)\\s*[:：]\\s*([A-Za-z0-9-]{3,15})(?![A-Za-z0-9*＊-])/);"
            + "var codes=[].slice.call(logistics.matchAll(/(?:物流单号|运单号码?|快递单号|运单编号|配送单号|货运单号)\\s*[:：]?\\s*([A-Za-z0-9-]{8,48})(?![A-Za-z0-9*＊-])/g)).map(function(m){return m[1];});"
            + "var carrier=['京东物流','京东快递','顺丰速运','顺丰快递','中通快递','圆通速递','申通快递','韵达快递','极兔速递','邮政快递','德邦快递'].filter(function(v){return logistics.indexOf(v)>=0;})[0]||'';"
            + "return {title:title,image:pic,status:status,logistics:logistics,codes:codes,carrier:carrier,pickupCode:(ticket&&codes.length<=1)?ticket[1]:''};"
            + "}).filter(function(r){return r.codes.length>0||r.pickupCode;});"
            + "return JSON.stringify({state:rows.length?'orders':'empty',items:rows,title:document.title});"
            + "})()";

    public static final String JD_CLICK_ALL = "(function(){var els=[].slice.call(document.querySelectorAll('a,div,span,button'));for(var i=0;i<els.length;i++){var s=(els[i].textContent||'').trim();if(s==='全部订单'||s==='查看全部订单'){els[i].click();return 'clicked';}}var m=document.querySelector('.my_order_entrance');if(m){m.click();return 'entrance';}return 'none';})()";
    public static final String SCROLL_BOTTOM = "window.scrollTo(0, document.body.scrollHeight); 'ok'";

    public static final String JD_DISCOVER = "(function(){function txt(el){return el?(el.textContent||'').replace(/\\s+/g,' ').trim():'';}"
            + "function cardOf(el){var n=el;while(n&&n.parentElement){n=n.parentElement;if(n.querySelector&&n.querySelector('[class*=\"order_item\"]'))return n;}return null;}"
            + "var out=[],seen={};[].slice.call(document.querySelectorAll('[class*=\"order_state\"]')).forEach(function(st){var card=cardOf(st)||st.parentElement;if(!card)return;"
            + "var ep=card.querySelector('[data-eparam]');var json={};if(ep){var raw=ep.getAttribute('data-eparam')||'';try{json=JSON.parse(raw)}catch(e){try{json=JSON.parse(raw.replace(/&quot;/g,'\"'))}catch(e2){}}}"
            + "var id=String(json.orderid||'');if(!/^\\d{8,}$/.test(id)||seen[id])return;seen[id]=1;var cardTxt=txt(card);"
            + "var im=card.querySelector('img');var img=(im&&(im.getAttribute('data-lazy-img')||im.getAttribute('data-src')||im.src))||'';if(img.indexOf('//')===0)img='https:'+img;"
            + "out.push({orderId:id,statusHint:txt(st),shopName:txt(card.querySelector('[class*=\"shop_title\"]')),itemTitle:txt(card.querySelector('[class*=\"desc\"]')),delivery:txt(card.querySelector('[class*=\"order_wuliubar\"]')),timeText:'',image:img});});"
            + "return JSON.stringify({items:out,url:location.href,title:document.title,body:(document.body.innerText||'').slice(0,1500)});})()";

    // ---------- 拼多多 ----------
    public static final String PDD_ORDERS = "https://mobile.yangkeduo.com/orders.html";
    public static final String PDD_LOGIN = "https://mobile.yangkeduo.com/login.html";

    public static final String PDD_DISCOVER = "(function(){var out=[],seen={};var as=[].slice.call(document.querySelectorAll('a[href*=\"order_sn\"],a[href*=\"order_detail\"]'));"
            + "as.forEach(function(a){var m=(a.getAttribute('href')||'').match(/order_sn=([0-9]{6,}-?[0-9]{6,})/);if(!m)return;var id=m[1];if(seen[id])return;seen[id]=1;"
            + "var card=a;for(var i=0;i<6&&card.parentElement;i++){card=card.parentElement;if((card.innerText||'').length>60)break;}"
            + "var im=card.querySelector('img');var img=(im&&(im.getAttribute('data-src')||im.getAttribute('src')))||'';if(img.indexOf('//')===0)img='https:'+img;"
            + "out.push({orderSn:id,text:(card.innerText||'').replace(/\\s+/g,' ').slice(0,400),image:img});});"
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
            String img = Json.str(it, "image");
            if (!img.isEmpty() && img.startsWith("http")) p.imageUrl = img;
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

    /** 解析京东电脑版订单卡片提取结果 */
    public static List<PackageItem> parseJdPc(String raw) {
        List<PackageItem> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        Map<String, Object> env = Json.parseObject(raw);
        for (Object o : Json.list(env, "items")) {
            Map<String, Object> it = Json.obj(o);
            String title = Json.str(it, "title");
            String status = Json.str(it, "status");
            String logistics = Json.str(it, "logistics");
            String carrier = Json.str(it, "carrier");
            String pickup = Json.str(it, "pickupCode");
            List<Object> codes = new ArrayList<>();
            Object codesObj = it.get("codes");
            if (codesObj instanceof List) {
                for (Object c : (List<?>) codesObj) codes.add(c);
            }
            String combined = (title + " " + status + " " + logistics).trim();
            TextParser.Parsed parsed = TextParser.parse(combined);
            String number = "";
            if (codes.size() == 1) number = String.valueOf(codes.get(0)).trim().toUpperCase();
            if (number.isEmpty() && !parsed.trackingNumber.isEmpty()) number = parsed.trackingNumber;
            if (number.isEmpty() && pickup.isEmpty() && parsed.pickupCode.isEmpty()) continue;
            PackageItem p = new PackageItem();
            p.trackingNumber = !number.isEmpty() ? number : ("CODE-" + (pickup.isEmpty() ? parsed.pickupCode : pickup)).toUpperCase();
            p.carrierCode = parsed.carrierCode;
            if (!carrier.isEmpty()) {
                String cc = Carriers.codeByName(carrier);
                if (!cc.isEmpty()) p.carrierCode = cc;
            }
            p.carrierName = p.carrierCode.isEmpty() ? (carrier.isEmpty() ? "未知承运商" : carrier) : Carriers.nameOf(p.carrierCode);
            p.pickupCode = pickup.isEmpty() ? parsed.pickupCode : pickup;
            p.pickupCodeState = p.pickupCode.isEmpty() ? "" : "ok";
            p.stationName = parsed.station;
            p.title = title.isEmpty() ? "京东订单" : title;
            if (p.title.length() > 40) p.title = p.title.substring(0, 40) + "…";
            String img = Json.str(it, "image");
            if (!img.isEmpty() && img.startsWith("http")) p.imageUrl = img;
            Status st;
            if (!p.pickupCode.isEmpty() || combined.matches(".*(待取件|待自提|已入柜|已入库|驿站代收).*")) st = Status.PICKUP;
            else if (combined.matches(".*(已完成|已签收|已收货|交易完成|已取件|本人签收).*")) st = Status.DELIVERED;
            else if (combined.matches(".*(派送中|配送中).*")) st = Status.OUT_FOR_DELIVERY;
            else if (combined.matches(".*(已发货|运输中|已揽收|已出库|已送达|待收货).*")) st = Status.IN_TRANSIT;
            else if (combined.matches(".*(待发货|待出库|备货|已下单).*")) st = Status.PICKED_UP;
            else st = parsed.status != null ? parsed.status : Status.IN_TRANSIT;
            p.status = st;
            String ctx = parsed.context.isEmpty() ? (logistics.isEmpty() ? status : logistics) : parsed.context;
            if (ctx.length() > 120) ctx = ctx.substring(0, 120) + "…";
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
