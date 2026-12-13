-- D-30: the 5 l sunflower oil shared the picture of the 1 l one and now has its own (like V020). A replaced picture is not touched.
UPDATE product SET image_url = replace(image_url, '/product-images/sunflower-oil.webp', '/product-images/sunflower-oil-5l.webp')
 WHERE is_demo AND name_ru = 'Масло подсолнечное рафинированное 5 л' AND image_url LIKE '%/product-images/sunflower-oil.webp';
