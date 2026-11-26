const m = "M/N: PR0G5O-38N".match(/(?:MOD(?:EL)?|M\/N|MODEL NO)[.:\s]*([A-Z0-9*?.-]{4,20})/);
console.log(m ? m[1] : "no match");
