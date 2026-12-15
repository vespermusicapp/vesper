export default {
  "apiVersion": 1,
  "id": "vesper.example.quick-links",
  "name": "Quick links",
  "version": "1.0.0",
  "cards": [
    {
      "id": "discover",
      "slot": "home",
      "title": "Find your next favorite",
      "components": [
        {"type": "text", "text": "A native card installed through Vesper Extensions."},
        {"type": "button", "label": "Discover music", "action": "search"},
        {"type": "button", "label": "Open library", "action": "library"}
      ]
    }
  ],
  "home": {"moveToTop": ["recent"]}
};
