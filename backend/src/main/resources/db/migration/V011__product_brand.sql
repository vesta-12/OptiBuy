-- D-34: the brand is part of the product. An offer bound to a product has the brand of the product, not the brand its supplier typed.
update offer o
set brand = p.brand
from product p
where o.product_id = p.id
  and o.brand is distinct from p.brand;

