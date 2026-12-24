import io, zlib, colorsys, urllib.request
from PIL import Image
from playwright.sync_api import sync_playwright
errs=[]
calls=lambda: urllib.request.urlopen('http://localhost:8201/calls').read().decode()
with sync_playwright() as p:
    b=p.chromium.launch(executable_path='/usr/bin/google-chrome',args=['--no-sandbox'])
    def art(r):
        k=zlib.crc32(r.request.url.encode()); w,h=(256,59) if 'tiles' in r.request.url else (512,774); c=tuple(int(255*v) for v in colorsys.hsv_to_rgb(k%97/97,.55,.6)); o=io.BytesIO(); Image.new('RGB',(w,h),c).save(o,'PNG'); r.fulfill(body=o.getvalue(),content_type='image/png')
    def page(port):
        c=b.new_context(viewport={'width':390,'height':800},device_scale_factor=1.5,has_touch=True,is_mobile=True,locale='es-ES'); g=c.new_page(); c.route('**://art.hearthstonejson.com/**',art)
        g.on('pageerror',lambda e:errs.append(str(e))); g.on('console',lambda m:errs.append(m.text) if m.type=='error' and 'favicon' not in m.text else None)
        g.goto(f'http://localhost:{port}/'); g.wait_for_timeout(300); return g
    def full(g,name):
        h=g.evaluate("document.querySelector('main').scrollHeight+document.querySelector('nav').offsetHeight"); g.set_viewport_size({'width':390,'height':min(int(h)+4,2600)}); g.wait_for_timeout(150); g.screenshot(path=f'out/p_{name}.png')
        ov=g.evaluate("[...document.querySelectorAll('main *')].filter(e=>e.getBoundingClientRect().right>391&&!e.closest('.chips')).map(e=>e.className+':'+e.textContent.slice(0,30)).slice(0,4)")
        if ov: errs.append(f'{name} se sale: {ov}')
        g.set_viewport_size({'width':390,'height':800})
    g=page(8201); full(g,'panel'); all=g.inner_text('.kpi .side b'); assert g.inner_text('nav').split()==['Panel','Mulligan','Meta','Ajustes']
    g.select_option('[data-f=rival]',index=1); g.wait_for_timeout(100); assert g.inner_text('.kpi .side b')!=all; g.click('[data-do=clear]'); assert g.inner_text('.kpi .side b')==all
    g.select_option('[data-f=hero]',index=1); g.select_option('[data-f=turn]','first'); g.click('[data-do=days][data-id="7"]'); g.wait_for_timeout(80); full(g,'filtros'); g.click('[data-do=clear]')
    g.click('[data-do=dates]'); g.fill('#from','2027-01-10'); g.fill('#to','2027-01-12'); g.click('dialog [data-y]'); g.wait_for_timeout(60); assert '10 ene' in g.inner_text('.chips'); g.click('[data-do=clear]')
    g.click('[data-do=match]'); full(g,'partida'); assert 'Mulligan' in g.inner_text('main') and 'Corregir o eliminar' in g.inner_text('main'); g.click('[data-do=original]'); g.wait_for_timeout(60); assert 'openOriginal {"route":"match/m0"}' in calls(), calls(); g.click('[data-do=back]')
    g.click('[data-do=history]'); g.click('[data-do=result][data-id=UNKNOWN]'); g.click('[data-do=match]'); full(g,'sinresultado'); assert 'solo está en los paneles' in g.inner_text('main'); g.click('[data-do=flip][data-r=WIN]'); assert 'Victoria' in g.inner_text('h1'); g.click('[data-do=back]'); assert 'No hay ninguna' in g.inner_text('main'); g.click('[data-do=back]')
    g.click('[data-do=native][data-m=export]'); g.click('[data-do=original][data-r=stats]'); assert 'export' in calls() and '"route":"stats"' in calls()
    g.click('[data-tab=decks]'); full(g,'mulligan'); g.click('.row:has-text("Mi mazo de siempre")'); g.wait_for_timeout(900); full(g,'mazo'); t=g.inner_text('main'); assert 'Qué se queda la gente' in t and 'más se juega ahora' in t and 'Con tus partidas' in t, t[:400]
    g.click('[data-do=original]'); assert 'deck/a%20b%2F%C3%B1' in calls(), calls(); g.click('[data-do=copy]'); g.click('.stack [data-do=metaDeck]'); g.wait_for_timeout(700); g.click('[data-do=saveMeta]'); g.wait_for_timeout(50); assert 'saveDeck {"name"' in calls() and 'AAE' in calls().split('saveDeck')[1]
    g.click('[data-tab=meta]'); full(g,'meta'); assert 'Nivel 1' in g.inner_text('main'); g.click('[data-do=archetype]'); g.click('[data-do=back]')
    for v in ('decks','rising','arena'): g.click(f'[data-do=view][data-id={v}]'); g.wait_for_timeout(700)
    full(g,'arena')
    g.click('[data-tab=settings]'); full(g,'ajustes'); g.uncheck('#showMulligan'); g.evaluate("(()=>{const i=document.querySelector('#mulliganShift');i.value=0.12;i.onchange()})()"); s=g.evaluate("api('settings')"); assert s['showMulligan']==False and abs(s['mulliganShift']-.12)<1e-6, s; g.check('#showMulligan')
    g.check('#autoSw'); g.wait_for_timeout(100); full(g,'ajustes_auto'); assert 'Acceso a datos de uso' in g.inner_text('main'); g.click('[data-m=openUsage]'); g.evaluate("onNative('changed',{})"); g.wait_for_timeout(400); assert 'Listo. Al entrar' in g.inner_text('main'); g.uncheck('#autoSw')
    g.click('[data-m=openApp]'); assert 'openApp' in calls(); g.click('[data-tab=meta]'); assert g.evaluate('goBack()')==True and g.evaluate('goBack()')==False
    e=page(8202); full(e,'vacio'); assert 'se llena solo' in e.inner_text('main'); e.click('[data-tab=decks]'); full(e,'vacio_mazos'); assert 'Aún no tienes mazos' in e.inner_text('main'); e.click('[data-tab=meta]'); e.click('[data-tab=settings]')
    b.close()
print('errores:',errs)
