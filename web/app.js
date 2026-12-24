(() => {
  const form = document.querySelector("#search-form");
  const input = document.querySelector("#query");
  const searchButton = document.querySelector("#search-button");
  const status = document.querySelector("#status");
  const loading = document.querySelector("#loading-indicator");
  const results = document.querySelector("#results");
  const related = document.querySelector("#related-keywords");
  const relatedList = document.querySelector("#related-list");
  const tabs = Array.from(document.querySelectorAll(".tab"));
  const state = {
    tab: "all",
    data: null,
    sessionId: "",
    query: "",
    expanded: new Map()
  };

  function text(value) {
    return value == null ? "" : String(value);
  }

  function safeUrl(value) {
    const raw = text(value).trim();
    try {
      const parsed = new URL(raw);
      return parsed.protocol === "http:" || parsed.protocol === "https:" ? parsed.href : "";
    } catch {
      return "";
    }
  }

  function link(label, url, className) {
    const target = safeUrl(url);
    const anchor = document.createElement("a");
    anchor.className = className || "";
    anchor.textContent = label;
    if (target) {
      anchor.href = target;
      anchor.target = "_blank";
      anchor.rel = "noopener noreferrer";
    } else {
      anchor.setAttribute("aria-disabled", "true");
      anchor.classList.add("is-disabled");
    }
    return anchor;
  }

  function element(tag, className, content) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (content != null) node.textContent = content;
    return node;
  }

  function formatScore(score) {
    const value = Number(score);
    return Number.isFinite(value) ? value.toFixed(1) : "0.0";
  }

  function setLoading(isLoading) {
    searchButton.disabled = isLoading;
    input.disabled = isLoading;
    loading.hidden = !isLoading;
  }

  async function postForm(path, values) {
    const response = await fetch(path, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded;charset=UTF-8" },
      body: new URLSearchParams(values)
    });
    const payload = await response.json();
    if (!response.ok) throw new Error(payload.error || "請求失敗，請稍後再試。");
    return payload;
  }

  async function search(query) {
    const normalized = query.trim();
    if (!normalized) {
      input.focus();
      status.textContent = "請先輸入搜尋關鍵字。";
      return;
    }
    state.query = normalized;
    state.data = null;
    state.sessionId = "";
    state.expanded.clear();
    state.tab = "all";
    tabs.forEach(tab => tab.classList.toggle("is-active", tab.dataset.tab === "all"));
    related.hidden = true;
    results.replaceChildren();
    results.append(createNotice("正在搜尋商品與穿搭文章，請稍候。", false));
    status.textContent = `正在搜尋「${normalized}」…`;
    setLoading(true);

    try {
      const payload = await postForm("/api/search", { query: normalized });
      state.data = payload;
      state.sessionId = payload.sessionId || "";
      renderRelated(payload.relatedKeywords || []);
      renderResults();
      const shoppingCount = (payload.shopping?.results || []).length;
      const outfitCount = (payload.outfit?.articles || []).length;
      status.textContent = `「${normalized}」搜尋完成：購物 ${shoppingCount} 筆、穿搭 ${outfitCount} 篇。`;
    } catch (error) {
      status.textContent = error.message || "搜尋失敗，請稍後再試。";
      results.replaceChildren(createNotice(status.textContent, true));
      updateCounts(0, 0);
    } finally {
      setLoading(false);
    }
  }

  function updateCounts(shoppingCount, outfitCount) {
    document.querySelector("#count-shopping").textContent = shoppingCount;
    document.querySelector("#count-outfit").textContent = outfitCount;
    document.querySelector("#count-all").textContent = shoppingCount + outfitCount;
  }

  function renderRelated(keywords) {
    relatedList.replaceChildren();
    const unique = Array.from(new Set(keywords.map(text).map(value => value.trim()).filter(Boolean)));
    related.hidden = unique.length === 0;
    unique.forEach(keyword => {
      const button = element("button", "chip", keyword);
      button.type = "button";
      button.addEventListener("click", () => {
        const current = input.value.trim();
        if (!current.includes(keyword)) input.value = current ? `${current} ${keyword}` : keyword;
        input.focus();
      });
      relatedList.append(button);
    });
  }

  function renderResults() {
    const data = state.data;
    if (!data) return;
    const shopping = data.shopping || {};
    const outfit = data.outfit || {};
    const products = shopping.results || [];
    const articles = outfit.articles || [];
    updateCounts(products.length, articles.length);

    const visible = [];
    if (state.tab === "all" || state.tab === "shopping") {
      products.forEach((product, index) => visible.push(createProductCard(product, index + 1)));
      if (products.length === 0) {
        visible.push(createNotice(
          shopping.errorMessage || (shopping.successful === false
            ? "購物搜尋暫時失敗。"
            : "目前沒有找到可用的服飾商品。"),
          shopping.successful === false));
      }
    }
    if (state.tab === "all" || state.tab === "outfit") {
      articles.forEach((article, index) => visible.push(createArticleCard(article, index, index + 1)));
      if (articles.length === 0) {
        visible.push(createNotice(
          outfit.errorMessage || (outfit.successful === false
            ? "穿搭搜尋暫時失敗。"
            : "目前沒有找到相關穿搭內容。"),
          outfit.successful === false));
      }
    }
    results.replaceChildren(...visible);
  }

  function createNotice(message, isError) {
    const card = element("div", `notice-card${isError ? " is-error" : ""}`);
    card.setAttribute("role", isError ? "alert" : "status");
    card.append(element("strong", "", isError ? "目前無法完成搜尋" : "搜尋提示"));
    card.append(element("p", "", message));
    return card;
  }

  function createCardShell(rank, score) {
    const card = element("article", "result-card");
    const top = element("div", "card-topline");
    top.append(element("span", "rank-badge", `TOP ${rank}`));
    top.append(element("span", "raw-score", `原始總分 ${formatScore(score)}`));
    card.append(top);
    return card;
  }

  function createTags(values) {
    const tags = element("div", "tag-list");
    const unique = Array.from(new Set(values.map(text).map(value => value.trim()).filter(Boolean)));
    unique.slice(0, 8).forEach(value => tags.append(element("span", "tag", value)));
    if (tags.childElementCount === 0) return null;
    return tags;
  }

  function createArticleCard(article, index, rank) {
    const card = createCardShell(rank, article.score);
    card.append(element("p", "result-kind", article.source || "穿搭靈感"));
    const title = element("h2", "result-title");
    title.append(link(article.title || article.url || "未命名文章", article.url));
    card.append(title);
    if (article.summary) card.append(element("p", "result-summary", article.summary));
    const tags = createTags((article.matchedKeywords || []).map(item => item.name));
    if (tags) card.append(tags);

    const actions = element("div", "card-actions");
    actions.append(link("前往網站", article.url, "button button-outline"));
    const toggle = element("button", "subpage-toggle", "查看子網頁");
    toggle.type = "button";
    toggle.setAttribute("aria-expanded", "false");
    toggle.append(element("span", "chevron"));
    const subpageArea = element("div", "subpage-list");
    subpageArea.hidden = true;
    toggle.addEventListener("click", () => toggleSubpages(toggle, subpageArea, article, index));
    actions.append(toggle);
    card.append(actions, subpageArea);
    return card;
  }

  async function toggleSubpages(button, container, article, index) {
    const expanded = button.getAttribute("aria-expanded") === "true";
    if (expanded) {
      button.setAttribute("aria-expanded", "false");
      button.firstChild.textContent = "查看子網頁";
      container.hidden = true;
      return;
    }
    button.setAttribute("aria-expanded", "true");
    button.firstChild.textContent = "收合子網頁";
    container.hidden = false;
    container.replaceChildren(createNotice("正在尋找符合搜尋條件的子網頁…", false));
    if (state.expanded.has(index)) {
      renderSubpages(container, state.expanded.get(index));
      return;
    }
    button.disabled = true;
    try {
      const group = await postForm("/api/subpages", {
        sessionId: state.sessionId,
        articleIndex: String(index),
        query: state.query
      });
      state.expanded.set(index, group);
      renderSubpages(container, group);
    } catch (error) {
      container.replaceChildren(createNotice(error.message || "子網頁載入失敗，請再試一次。", true));
      button.setAttribute("aria-expanded", "false");
      button.firstChild.textContent = "查看子網頁";
    } finally {
      button.disabled = false;
    }
  }

  function renderSubpages(container, group) {
    const children = group.children || [];
    if (children.length === 0) {
      container.replaceChildren(createNotice("沒有找到符合搜尋條件的子網頁。", false));
      return;
    }
    container.replaceChildren();
    children.forEach(child => {
      const row = element("div", "subpage-row");
      row.append(link(child.title || child.url || "未命名子網頁", child.url));
      row.append(element("span", "subpage-score", `原始總分 ${formatScore(child.score)}`));
      container.append(row);
    });
  }

  function createProductCard(item, rank) {
    const product = item.product || {};
    const titleText = product.title || item.title || "未命名商品";
    const card = createCardShell(rank, item.score);
    const layout = element("div", "product-layout");
    const imageWrap = element("div", "product-image-wrap", "暫無商品圖片");
    const imageUrl = safeUrl(product.imageUrl);
    if (imageUrl) {
      const image = document.createElement("img");
      image.className = "product-image";
      image.src = imageUrl;
      image.alt = titleText;
      image.loading = "lazy";
      image.addEventListener("error", () => imageWrap.replaceChildren(
        element("span", "", "商品圖片無法載入")));
      imageWrap.replaceChildren(image);
    }
    const details = element("div", "product-details");
    details.append(element("p", "result-kind", product.brand || product.source || "服飾商品"));
    const title = element("h2", "result-title");
    title.append(link(titleText, product.url || item.url));
    details.append(title);
    const price = Number(product.price);
    if (Number.isFinite(price) && price > 0) {
      details.append(element("p", "product-price", `NT$ ${price.toLocaleString("zh-TW")}`));
    }
    const tagValues = [
      product.gender,
      product.category,
      product.subCategory,
      ...(product.styles || []),
      ...(product.colors || []),
      ...(product.materials || [])
    ];
    const tags = createTags(tagValues);
    if (tags) details.append(tags);
    if (product.description) details.append(element("p", "result-summary", product.description));
    layout.append(imageWrap, details);
    card.append(layout);
    const actions = element("div", "card-actions");
    actions.append(link("前往網站", product.url || item.url, "button button-outline"));
    card.append(actions);
    return card;
  }

  form.addEventListener("submit", event => {
    event.preventDefault();
    search(input.value);
  });

  document.querySelectorAll(".quick-chip").forEach(button => {
    button.addEventListener("click", () => {
      const value = button.textContent.trim();
      const current = input.value.trim();
      if (!current.includes(value)) input.value = current ? `${current} ${value}` : value;
      input.focus();
    });
  });

  tabs.forEach(tab => {
    tab.addEventListener("click", () => {
      state.tab = tab.dataset.tab;
      tabs.forEach(item => item.classList.toggle("is-active", item === tab));
      if (state.data) renderResults();
    });
  });
})();
