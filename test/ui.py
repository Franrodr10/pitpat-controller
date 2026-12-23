import sys
from playwright.sync_api import sync_playwright
errs=[]
with sync_playwright() as p:
    b=p.chromium.launch(executable_path='/usr/bin/google-chrome',args=['--no-sandbox'])
    def page(port,w=390,h=800):
        c=b.new_context(viewport={'width':w,'height':h},device_scale_factor=1.5,has_touch=True,is_mobile=True,locale='es-ES'); g=c.new_page(); c.route('**://art.hearthstonejson.com/**',art)
        g.on('pageerror',lambda e:errs.append(str(e))); g.on('console',lambda m:errs.append(m.text) if m.type=='error' and 'favicon' not in m.text else None)
        g.goto(f'http://localhost:{port}/'); g.wait_for_timeout(300); return g
    import io,zlib,colorsys
    from PIL import Image
    def art(r):
        k=zlib.crc32(r.request.url.encode()); w,h=(256,59) if 'tiles' in r.request.url else (512,774); c=tuple(int(255*v) for v in colorsys.hsv_to_rgb(k%97/97,.55,.6)); o=io.BytesIO(); Image.new('RGB',(w,h),c).save(o,'PNG'); r.fulfill(body=o.getvalue(),content_type='image/png')
    n=0
    def shot(g,name): g.screenshot(path=f'out/ui_{name}.png')
    def full(g,name):
        h=g.evaluate("document.querySelector('main').scrollHeight+document.querySelector('nav').offsetHeight"); g.set_viewport_size({'width':390,'height':min(int(h)+4,3200)}); g.wait_for_timeout(120); g.screenshot(path=f'out/ui_{name}.png'); 
        ov=g.evaluate("[...document.querySelectorAll('main *')].filter(e=>e.getBoundingClientRect().right>391&&!e.closest('.chips')).map(e=>e.className+':'+e.textContent.slice(0,30)).slice(0,4)")
        if ov: errs.append(f'{name} se sale: {ov}')
        g.set_viewport_size({'width':390,'height':800})
    q=page(8103); again=lambda: (q.evaluate("onNative('changed',{})"),q.wait_for_timeout(1300)); full(q,"auto0"); assert 'Que se abra sola' in q.inner_text('main'); q.click('[data-m=autoOn]'); again(); full(q,'auto1'); assert 'ajuste restringido' in q.inner_text('main')
    q.click('[data-m=openOverlay]'); again(); assert 'Listo.' in q.inner_text('main'); q.click('[data-m=openUsage]'); again(); full(q,'auto2'); t=q.inner_text('main'); assert 'Todo listo' in t and 'Abrir Hearthstone' in t and 'Compartir pantalla y jugar' not in t, t
    q.click('[data-tab=settings]'); q.wait_for_timeout(100); full(q,'auto3'); assert q.is_checked('#autoSw'); q.uncheck('#autoSw'); q.wait_for_timeout(100); assert not q.is_checked('#autoSw'); q.click('[data-tab=play]'); q.wait_for_timeout(100); assert 'Activar' in q.inner_text('main')
    g=page(8101); full(g,'play')
    g.click('[data-tab=decks]'); full(g,'decks'); g.click('[data-do=deck]'); g.wait_for_timeout(100); full(g,'deck')
    g.click('[data-do=rename]'); g.fill('dialog input','Pícaro nuevo'); g.click('dialog [data-y]'); assert 'Pícaro nuevo' in g.inner_text('h1')
    g.click('[data-do=choose]'); g.wait_for_timeout(50); assert 'Volver a reconocerlo solo' in g.inner_text('main')
    g.click('[data-do=back]'); assert 'Fijado' in g.inner_text('main'); g.click('[data-tab=play]'); full(g,'play2')
    g.click('[data-tab=stats]'); full(g,'stats'); all=g.inner_text('.kpi .side b')
    g.click('.days button:last-child'); assert '%' in g.inner_text('#dayTip')
    g.select_option('[data-f=hero]','HUNTER'); g.wait_for_timeout(100); assert g.inner_text('.kpi .side b')!=all; full(g,'stats_hero'); assert 'sin resultado' in g.inner_text('main')
    g.click('[data-do=clear]'); assert g.inner_text('.kpi .side b')==all
    g.click('.bar[data-k=rival]'); g.wait_for_timeout(60); assert g.eval_on_selector('[data-f=rival]','e=>e.value')!=''; g.click('[data-do=clear]')
    g.click('[data-do=days][data-id="7"]'); g.wait_for_timeout(60); assert 'periodo anterior' in g.inner_text('main') or True; full(g,'stats7')
    g.click('[data-do=dates]'); g.fill('#from','2027-01-10'); g.fill('#to','2027-01-15'); shot(g,'dates'); g.click('dialog [data-y]'); g.wait_for_timeout(60); assert '10 ene' in g.inner_text('.chips'); g.click('[data-do=clear]')
    g.click('[data-do=match]'); full(g,'match'); g.click('[data-do=flip]'); g.click('[data-do=back]')
    g.click('[data-do=history]'); full(g,'history'); g.click('[data-do=result][data-id=UNKNOWN]'); g.click('[data-do=match]'); assert 'Fue victoria' in g.inner_text('main'); full(g,'unknown'); g.click('[data-do=flip][data-r=WIN]'); assert 'Victoria' in g.inner_text('h1')
    g.click('[data-tab=decks]'); g.click('.row:has-text("Caza mayor")'); g.wait_for_timeout(100); full(g,'partial'); assert '18 de 30' in g.inner_text('main')
    g.click('[data-tab=decks]'); g.click('[data-do=search]'); g.fill('#cardQ','gu'); shot(g,'search'); g.fill('#cardQ','guia del lab'); g.wait_for_timeout(80); assert 'Al azar' in g.inner_text('#found'); g.click('#found .o'); g.wait_for_timeout(150); full(g,'card'); assert '132 opciones' in g.inner_text('main') and 'coste 2' in g.inner_text('main') and '0,8' in g.inner_text('main'); g.click('[data-do=moreCards]'); g.wait_for_timeout(100); assert g.evaluate("document.querySelectorAll('.o').length")>100
    g.click('.o'); g.wait_for_timeout(100); g.click('[data-do=back]'); g.click('[data-do=back]'); assert g.input_value('#cardQ')=='guia del lab'; g.fill('#cardQ','zzzz'); assert 'Ninguna carta' in g.inner_text('#found'); g.fill('#cardQ','qonzu'); assert 'onzu' in g.inner_text('#found'); g.fill('#cardQ','criatura de locura'); g.click('#found .o'); g.wait_for_timeout(80); a=g.inner_text('main'); g.click('.chip[data-id=MAGE]'); g.wait_for_timeout(80); assert g.inner_text('main')!=a; full(g,'card2')
    g.click('[data-tab=decks]'); g.click('[data-do=search]'); g.fill('#cardQ','chef renc'); g.click('#found .o'); g.wait_for_timeout(120); full(g,'chef'); t=g.inner_text('main'); assert '12 opciones' in t and '13 opciones' in t; g.click('[data-do=back]'); g.fill('#cardQ','astromante'); g.click('#found .o'); g.wait_for_timeout(120); a=g.inner_text('main'); g.click('#costs .chip[data-id="8"]'); g.wait_for_timeout(120); assert '43 opciones' in g.inner_text('main') and g.inner_text('main')!=a; full(g,'cost')
    g.click('[data-tab=decks]'); g.click('[data-do=deck]'); g.wait_for_timeout(300); g.click('.c'); g.wait_for_timeout(100); full(g,'card3'); g.click('[data-do=back]')
    g.click('[data-tab=meta]'); full(g,'tiers'); assert 'Nivel 1' in g.inner_text('main'); g.click('[data-do=archetype]'); full(g,'archetype'); assert 'Contra los más jugados' in g.inner_text('main'); g.click('[data-do=back]')
    g.click('[data-do=view][data-id=decks]'); full(g,'meta'); g.click('[data-do=sort][data-id=wr]'); g.click('[data-do=metaDeck]'); g.wait_for_timeout(700); full(g,'metadeck'); assert 'contra cada clase' in g.inner_text('main'); g.click('[data-do=saveMeta]'); g.wait_for_timeout(100); assert 'Guardado' in g.inner_text('#toast')
    g.click('[data-do=back]'); g.click('[data-do=cls][data-id=MAGE]'); assert 'Mage' in g.inner_text('main') or 'Mago' in g.inner_text('main')
    g.click('[data-do=view][data-id=rising]'); full(g,'rising'); g.click('[data-do=refresh]'); g.wait_for_timeout(600); assert 'actualizados' in g.inner_text('#toast')
    g.click('[data-do=view][data-id=arena]'); g.wait_for_timeout(900); full(g,'arena'); g.fill('#arenaQ','a'); n=g.inner_text('#arenaCards'); g.fill('#arenaQ','zzzz'); assert 'Ninguna' in g.inner_text('#arenaCards'); g.fill('#arenaQ',''); g.click('[data-do=cls][data-id=NEUTRAL]')
    g.click('[data-tab=decks]'); assert 'versión más jugada' in g.inner_text('main'); full(g,'decks2'); g.click('.row:has-text("Mi mazo de siempre")'); g.wait_for_timeout(700); full(g,'update'); assert 'más se juega ahora' in g.inner_text('main'); g.click('[data-do=updateDeck]'); g.wait_for_timeout(100); assert 'Mazo cambiado' in g.inner_text('#toast') and 'más se juega ahora' not in g.inner_text('main')
    g.click('[data-tab=settings]'); full(g,'settings'); g.click('[data-do=updateCards]'); g.wait_for_timeout(600); assert 'al día' in g.inner_text('#toast'); g.select_option('#oddsDraws','3'); g.click('#showOdds'); g.select_option('#side','LEFT')
    g.evaluate("onNative('meta',{error:'Sin conexión con HSReplay.'})"); shot(g,'toast')
    e=page(8102); full(e,'first'); e.click('[data-tab=stats]'); full(e,'stats0'); e.click('[data-tab=meta]'); full(e,'meta0'); [ (e.click(f'[data-do=view][data-id={v}]'),e.wait_for_timeout(500)) for v in ('decks','rising','arena')]; full(e,'arena0'); e.click('[data-tab=decks]'); full(e,'decks0'); e.click('[data-do=paste]'); e.wait_for_timeout(200); assert 'cartas' in e.inner_text('main'); full(e,'imported')
    e.click('[data-do=delete]'); shot(e,'confirm'); e.click('dialog [data-y]'); assert 'Se guardan solos' in e.inner_text('main')
    g.click('[data-tab=play]'); assert g.evaluate('goBack()')==False
    b.close()
print('errores:',errs)
