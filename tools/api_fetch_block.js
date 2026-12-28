  /* ----- API surface. Each method calls the Takumi Java server (same origin, /api/...). -----
     The server sends ids as UUIDs and lean part and listing objects. This block turns them back into the
     objects the screens already use: it links each server part to the page's own catalog entry (images,
     blurbs, spec rows) by category and name, and copies prices and stock from the server so the database
     stays the source of truth. */
  const Api = (() => {
    async function call(method, path, body){
      let res;
      try {
        res = await fetch(path, {method, credentials:'same-origin',
          headers: body === undefined ? {} : {'Content-Type':'application/json'},
          body: body === undefined ? undefined : JSON.stringify(body)});
      } catch (e) { throw new ApiError(0, 'NETWORK', 'Cannot reach the Takumi server. Is it running?'); }
      if (res.status === 204) return null;
      let data = null;
      try { data = await res.json(); } catch (e) { /* no body */ }
      if (!res.ok) {
        const er = (data && data.error) || {};
        throw new ApiError(res.status, er.code || 'ERROR', er.message || 'Something went wrong on our side.');
      }
      return data;
    }
    const q = obj => Object.entries(obj).filter(([, v]) => v !== undefined && v !== null && v !== '').map(([k, v]) => encodeURIComponent(k) + '=' + encodeURIComponent(v)).join('&');

    /* Server id <-> page id, for parts and listings. */
    const partByUuid = {}, uuidByPart = {}, listingByUuid = {}, uuidByListing = {}, prebuiltCache = {};
    const uPart = id => uuidByPart[id] || id;
    const uListing = id => uuidByListing[id] || id;
    const logoByName = name => { const r = Catalog.RETAILERS.find(x => x.name === name); return r ? r.logoUrl : null; };

    function lpart(jp){
      const lp = partByUuid[jp.partId];
      if (!lp) throw new ApiError(500, 'UNKNOWN_PART', 'The server sent a part this page does not know: ' + jp.name);
      if (jp.blurb) lp.blurb = jp.blurb;   /* the text comes from the database, not from this page */
      if (jp.listings) syncListings(jp, lp);
      return lp;
    }
    function syncListings(jp, lp){
      jp.listings.forEach(jl => {
        const ll = lp.listings.find(l => l.retailerName === jl.retailer.name);
        if (!ll) return;
        listingByUuid[jl.listingId] = ll; uuidByListing[ll.listingId] = jl.listingId;
        ll.price = Number(jl.price); ll.inStock = !!jl.inStock;
        /* The server's seed timestamps are old and would mark every listing stale, so the page keeps its own
           unless the price sync has checked the listing more recently. */
        if (jl.lastCheckedAt && new Date(jl.lastCheckedAt) > new Date(ll.lastCheckedAt)) {
          ll.lastCheckedAt = jl.lastCheckedAt; ll.isStale = false;
        }
      });
      const open = lp.listings.filter(l => l.inStock);
      lp.bestListing = (open.length ? open : lp.listings).reduce((a, b) => b.price < a.price ? b : a);
    }
    const llisting = jl => listingByUuid[jl.listingId];

    const aRef = r => r ? {partId:(partByUuid[r.partId] || {partId:r.partId}).partId, name:r.name, categorySlug:r.categorySlug, slotLabel:r.slotLabel} : null;
    const aSuggestion = s => !s ? null : (s.kind === 'USE_LISTING'
      ? {kind:s.kind, buildPartId:s.buildPartId, listingId:(listingByUuid[s.listingId] || {listingId:s.listingId}).listingId, label:s.label}
      : {kind:s.kind, partId:(partByUuid[s.partId] || {partId:s.partId}).partId, label:s.label});
    const aIssues = (list, ids = true) => (list || []).map((i, n) => ({...(ids ? {issueId:'i-' + n} : {}), type:i.type === 'DUPLICATE_PART' ? 'INFO' : i.type, severity:i.severity,
      part:aRef(i.part), conflictingPart:aRef(i.conflictingPart), message:i.message, suggestion:aSuggestion(i.suggestion)}));

    const aBuild = b => ({buildId:b.buildId, name:b.name, status:b.status, mode:b.mode, currentStep:b.currentStep, updatedAt:b.updatedAt,
      parts:b.parts.map(r => ({buildPartId:r.buildPartId, part:lpart(r.part), listing:llisting(r.listing), quantity:r.quantity, slotLabel:r.slotLabel, lineTotal:r.lineTotal})),
      issues:aIssues(b.issues), totalPrice:b.totalPrice, tier:b.tier, hasBottleneck:b.hasBottleneck, flow:b.flow});

    function aPrebuilt(v){
      const components = v.components.map(c => ({part:lpart(c.part), quantity:c.quantity}));
      const box = components.find(c => c.part.category.slug === 'case');
      return {prebuiltId:v.prebuiltId, name:v.name, useCase:v.useCase, price:Number(v.price), retailerId:(Catalog.RETAILERS.find(r => r.name === v.retailerName) || {}).retailerId, retailerName:v.retailerName,
        productUrl:v.productUrl, components, tier:v.tier, imageUrl:box ? box.part.imageUrl : null, summary:v.summary, howItWorks:v.howItWorks};
    }

    const aCart = c => ({cartId:'cart', updatedAt:new Date().toISOString(),
      items:c.items.map(i => i.kind === 'PREBUILT'
        ? {cartItemId:i.cartItemId, kind:'PREBUILT', prebuilt:prebuiltCache[i.prebuiltId] || i.prebuilt, quantity:i.quantity, unitPrice:i.unitPrice, lineTotal:i.lineTotal,
           retailerName:i.retailerName, retailerLogoUrl:logoByName(i.retailerName)}
        : {cartItemId:i.cartItemId, kind:'PART', listing:llisting(i.listing), part:lpart(i.part), quantity:i.quantity, unitPrice:i.unitPrice, lineTotal:i.lineTotal,
           retailerName:i.retailerName, retailerLogoUrl:logoByName(i.retailerName)}),
      itemCount:c.itemCount, subtotal:c.subtotal,
      analysis:{issues:aIssues(c.issues), tier:c.tier, hasBottleneck:c.hasBottleneck, hasParts:c.hasParts}});

    let signedInAs = null;
    const aUser = u => { signedInAs = u.userId; return u; };
    const aOrder = o => ({orderId:o.orderId, userId:signedInAs, status:o.status, total:o.total, placedAt:o.placedAt,
      items:o.items.map(i => ({orderItemId:i.orderItemId, listingId:i.listingId ? (listingByUuid[i.listingId] || {listingId:i.listingId}).listingId : null, prebuiltId:i.prebuiltId,
        name:i.name, unitPrice:i.unitPrice, quantity:i.quantity, retailerName:i.retailerName, retailerLogoUrl:logoByName(i.retailerName),
        retailerUrl:i.retailerUrl, redirectedAt:i.redirectedAt, lineTotal:i.lineTotal}))});

    /* The three sample posts ship without photos (the server stores plain URLs), so draw their scenes here. */
    const SAMPLE_SCENES = {
      "A User's Build":[{monitors:2, accent:'#7A5CFF', accent2:'#306AFF'}, {monitors:2, accent:'#2B3A5C', accent2:'#6F42F2'}, {monitors:1, accent:'#3D6BFF', accent2:'#1B2F7A'}],
      'Shoebox 1440p':[{monitors:1, accent:'#2FB7C9', accent2:'#1F6FEB'}],
      'Edit Bay':[{monitors:2, accent:'#F08A24', accent2:'#D3478C'}]
    };
    const aPost = p => {
      const urls = (p.photos && p.photos.length) ? p.photos : (SAMPLE_SCENES[p.title] || []).map(sc => PartArt.battlestation(sc));
      const out = {postId:p.postId, title:p.title, description:p.description, photos:urls.map((url, i) => ({photoId:p.postId + '-' + (i + 1), url, sortOrder:i})),
        createdAt:p.createdAt, author:p.author, totalPrice:p.totalPrice, tier:p.tier};
      if (p.build) out.build = aBuild(p.build);
      return out;
    };

    /* Link every server part to the page's catalog entry and copy its prices. Runs before the first call
       returns, and again after a price sync so every screen shows the new prices. */
    async function loadPrices(){
      const results = await Promise.all(Catalog.categories.map(c => call('GET', '/api/categories/' + c.slug + '/parts')));
      results.forEach((r, i) => {
        const slug = Catalog.categories[i].slug;
        r.parts.forEach(jp => {
          const lp = Catalog.parts.find(p => p.category.slug === slug && p.name === jp.name);
          if (!lp) return;
          partByUuid[jp.partId] = lp; uuidByPart[lp.partId] = jp.partId;
          syncListings(jp, lp);
        });
      });
    }
    const ready = (async () => {
      await loadPrices();
      (await call('GET', '/api/prebuilts')).forEach(v => { prebuiltCache[v.prebuiltId] = aPrebuilt(v); });
    })();
    ready.catch(err => {
      const bar = document.createElement('div');
      bar.setAttribute('role', 'alert');
      bar.style.cssText = 'position:fixed;left:0;right:0;top:0;z-index:99;padding:12px 16px;background:#8B1E2D;color:#fff;font:14px/1.4 sans-serif;text-align:center';
      bar.textContent = 'Could not load from the Takumi server (' + (err && err.message) + '). Start the server and reload this page.';
      document.body.appendChild(bar);
    });
    const go = (method, path, body, map) => ready.then(() => call(method, path, body)).then(map || (x => x));

    const m = {
      /* Auth and account */
      me:() => go('GET', '/api/session', undefined, aUser),
      register:d => go('POST', '/api/session/register', {email:d.email, password:d.password, displayName:d.displayName}, aUser),
      login:d => go('POST', '/api/session/login', {email:d.email, password:d.password}, aUser),
      logout:() => go('POST', '/api/session/logout', undefined, aUser),
      updateProfile:patch => go('PATCH', '/api/me', patch, aUser),
      changePassword:d => go('PUT', '/api/me/password', {currentPassword:d.currentPassword, newPassword:d.newPassword}, () => ({ok:true})),
      deleteAccount:() => go('DELETE', '/api/me', undefined, aUser),
      updateSettings:patch => go('PATCH', '/api/me/settings', patch, aUser),

      /* Catalog */
      listCategories:() => ready.then(() => Catalog.categories),
      listParts:slug => go('GET', '/api/categories/' + encodeURIComponent(slug) + '/parts', undefined, r => ({category:Catalog.category(slug), parts:r.parts.map(lpart)})),
      getPart:id => go('GET', '/api/parts/' + uPart(id), undefined, lpart),
      getPriceHistory:id => go('GET', '/api/parts/' + uPart(id) + '/price-history'),
      search:text => go('GET', '/api/search?' + q({q:text}), undefined, r => ({parts:r.parts.map(lpart), brands:r.brands, prebuilts:r.prebuilts.map(aPrebuilt), posts:r.posts.map(aPost)})),

      /* Prebuilts */
      listPrebuilts:(f = {}) => go('GET', '/api/prebuilts?' + q({useCase:f.useCase, maxPrice:f.maxPrice}), undefined, r => r.map(aPrebuilt)),
      getPrebuilt:id => go('GET', '/api/prebuilts/' + id, undefined, aPrebuilt),
      comparePrebuilts:ids => go('POST', '/api/prebuilts/compare', {ids}, r => r.map(aPrebuilt)),

      /* Builds */
      listBuilds:() => go('GET', '/api/builds'),
      createBuild:d => go('POST', '/api/builds', d && d.mode ? {mode:d.mode} : {}, aBuild),
      getBuild:id => go('GET', '/api/builds/' + id, undefined, aBuild),
      updateBuild:(id, d) => go('PATCH', '/api/builds/' + id, d, aBuild),
      setBuildStep:(id, step) => go('PUT', '/api/builds/' + id + '/step', {step}, aBuild),
      getBuildOptions:(id, slug) => go('GET', '/api/builds/' + id + '/options/' + encodeURIComponent(slug), undefined,
        r => ({category:Catalog.category(slug), options:r.options.map(o => ({part:lpart(o.part), selected:o.selected, conflicts:aIssues(o.conflicts, false)})), hiddenCount:r.hiddenCount})),
      addBuildPart:(id, d) => go('POST', '/api/builds/' + id + '/parts', {partId:uPart(d.partId), listingId:d.listingId ? uListing(d.listingId) : undefined, quantity:d.quantity}, aBuild),
      setBuildPartListing:(id, bpId, listingId) => go('PUT', '/api/builds/' + id + '/parts/' + bpId + '/listing', {listingId:uListing(listingId)}, aBuild),
      removeBuildPart:(id, bpId) => go('DELETE', '/api/builds/' + id + '/parts/' + bpId, undefined, aBuild),
      suggestCheaper:(id, partId) => go('GET', '/api/builds/' + id + '/cheaper/' + uPart(partId), undefined, r => r.map(lpart)),
      saveBuild:id => go('POST', '/api/builds/' + id + '/save', undefined, aBuild),
      deleteBuild:id => go('DELETE', '/api/builds/' + id, undefined, () => ({ok:true})),
      publishBuild:(id, d) => go('POST', '/api/builds/' + id + '/publish', {title:d.title, description:d.description, photos:(d.photos || []).map(p => p.url)}, aPost),

      /* Cart */
      getCart:() => go('GET', '/api/cart', undefined, aCart),
      addCartListing:d => go('POST', '/api/cart/items', {listingId:uListing(d.listingId), quantity:d.quantity || 1}, aCart),
      addCartPrebuilt:id => go('POST', '/api/cart/prebuilts/' + id, undefined, aCart),
      addCartBuild:id => go('POST', '/api/cart/builds/' + id, undefined, aCart),
      setCartQuantity:(itemId, quantity) => go('PUT', '/api/cart/items/' + itemId, {quantity}, aCart),
      removeCartItem:itemId => go('DELETE', '/api/cart/items/' + itemId, undefined, aCart),
      checkout:() => go('POST', '/api/orders', undefined, aOrder),

      /* Orders */
      listOrders:() => go('GET', '/api/orders', undefined, r => r.map(aOrder)),
      getOrder:id => go('GET', '/api/orders/' + id, undefined, aOrder),
      markItemRedirected:(orderId, itemId) => go('POST', '/api/orders/' + orderId + '/items/' + itemId + '/redirect', undefined, aOrder),
      setOrderStatus:(orderId, status) => go('PUT', '/api/orders/' + orderId + '/status', {status}, aOrder),

      /* Showcase */
      listPosts:() => go('GET', '/api/posts', undefined, r => r.map(aPost)),
      getPost:id => go('GET', '/api/posts/' + id, undefined, aPost),
      copyPostToCart:id => go('POST', '/api/posts/' + id + '/copy-to-cart', undefined, aCart)
    };

    /* Help page controls. "Run price sync" asks the server to pull fresh prices from its price feed now
       (the server also does this on a timer), then reloads every price on the page. */
    const tools = {
      async runPriceSync(){
        const r = await go('POST', '/api/price-sync');
        await loadPrices();
        return r.changed;
      },
      reset(){
        try { localStorage.removeItem('takumi-active-build'); } catch (e) {}
        try { fetch('/api/session/logout', {method:'POST', credentials:'same-origin', keepalive:true}); } catch (e) {}
      }
    };
    return Object.assign({tools}, m);
  })();

  /* A whole prebuilt card opens its page, not only the name. */
  document.head.insertAdjacentHTML('beforeend', '<style>#pb-grid .part-card{cursor:pointer}</style>');
  document.addEventListener('click', e => {
    const card = e.target.closest('#pb-grid .part-card');
    if (!card || e.target.closest('a,button,label,input')) return;
    const link = card.querySelector('h3 a');
    if (link) location.hash = link.getAttribute('href');
  });
